import base64
import contextlib
import copy
import importlib.util
import io
import json
import os
from pathlib import Path
import stat
import subprocess
import tempfile
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location('runtime_config', Path(__file__).with_name('runtime_config.py'))
runtime = importlib.util.module_from_spec(spec)
spec.loader.exec_module(runtime)


def config():
    return runtime.validate({
        'APP_DOMAIN': 'market.example.org', 'POSTGRES_PASSWORD': 'database-password',
        'AUTH_JWT_SECRET': 'j' * 64, 'MINIO_ROOT_PASSWORD': 'storage-password',
        'MEDIA_CATALOG_INTERNAL_TOKEN': 'm' * 64,
        'CATALOG_COMMERCE_INTERNAL_TOKEN': 'c' * 64,
    })


def service(env, labels=None):
    return {'Spec': {'TaskTemplate': {'ContainerSpec': {'Env': [k + '=' + v for k, v in env.items()]}},
                     'Labels': labels or {}}}


class RuntimeConfigTests(unittest.TestCase):
    def test_catalog_and_commerce_share_credentials_and_internal_token(self):
        c = config()
        environments = runtime.service_environments(c)
        catalog, commerce = environments['catalog'], environments['commerce']
        for key in ('AUTH_JWT_SECRET', 'CATALOG_COMMERCE_INTERNAL_TOKEN',
                    'SPRING_DATASOURCE_USERNAME', 'SPRING_DATASOURCE_PASSWORD'):
            self.assertEqual(catalog[key], commerce[key])
        self.assertTrue(commerce['SPRING_DATASOURCE_URL'].endswith('?currentSchema=commerce,public'))
        self.assertEqual(catalog['CATALOG_COMMERCE_BASE_URL'], 'http://commerce:8084')
        self.assertEqual(environments['auth']['AUTH_COMMERCE_BASE_URL'], 'http://commerce:8084')
        self.assertEqual(environments['auth']['CATALOG_COMMERCE_INTERNAL_TOKEN'], c['CATALOG_COMMERCE_INTERNAL_TOKEN'])
        self.assertEqual(commerce['COMMERCE_CATALOG_BASE_URL'], 'http://catalog:8083')
        self.assertEqual(commerce['COMMERCE_CORS_ALLOWED_ORIGINS'], 'https://' + c['APP_DOMAIN'])
        self.assertEqual(commerce['POSTHOG_PROJECT_KEY'], '')
        self.assertEqual(commerce['POSTHOG_HOST'], 'https://eu.i.posthog.com')
        for invalid in ('', 'short'):
            with self.assertRaisesRegex(runtime.ConfigError, 'CATALOG_COMMERCE_INTERNAL_TOKEN'):
                runtime.validate({**c, 'CATALOG_COMMERCE_INTERNAL_TOKEN': invalid})

    def test_routing_rejects_auth_fallback_even_with_401(self):
        fallback = json.dumps({'detail': 'Active access token required'}) + '\n401'
        result = subprocess.CompletedProcess([], 0, fallback, '')
        with patch.object(runtime.subprocess, 'run', return_value=result), patch.object(runtime.time, 'sleep'):
            with self.assertRaisesRegex(runtime.ConfigError, 'did not reach Commerce'):
                runtime.verify_routing(config())

    def test_routing_checks_all_buyer_endpoints_with_production_origin(self):
        response = json.dumps({'detail': 'Access token required'}) + '\n401'
        with patch.object(runtime.subprocess, 'run', return_value=subprocess.CompletedProcess([], 0, response, '')) as command:
            runtime.verify_routing(config())
        args = [call.args[0] for call in command.call_args_list]
        endpoints = ('cart', 'wallet', 'orders', 'favorites', 'favorites/ids')
        self.assertEqual([cmd[-1] for cmd in args], ['https://market.example.org/api/v1/' + p for p in endpoints])
        for cmd in args:
            self.assertIn('Origin: https://market.example.org', cmd)

    def test_routing_rejects_favorites_cors_failure(self):
        success = subprocess.CompletedProcess([], 0, '{"detail":"Access token required"}\n401', '')
        blocked = subprocess.CompletedProcess([], 0, 'Invalid CORS request\n403', '')
        with patch.object(runtime.subprocess, 'run', side_effect=[success] * 3 + [blocked] * 12), patch.object(runtime.time, 'sleep'):
            with self.assertRaisesRegex(runtime.ConfigError, '/api/v1/favorites: HTTPS route did not reach Catalog'):
                runtime.verify_routing(config())

    def test_catalog_runtime_adds_favorites_without_replacing_existing_routes(self):
        c = config()
        label = 'traefik.http.routers.marketplace-catalog.rule'
        state = service(runtime.service_environments(c)['catalog'], {
            label: 'Host(`old.example.org`) && PathPrefix(`/api/v1/catalog/`)',
        })

        def inspect(name):
            return state if name == 'marketplace_catalog' else None

        def update(args, **kwargs):
            key, value = args[args.index('--label-add') + 1].split('=', 1)
            state['Spec']['Labels'][key] = value
            return subprocess.CompletedProcess(args, 0, '', '')

        with patch.object(runtime, 'inspect_service', side_effect=inspect), patch.object(runtime.subprocess, 'run', side_effect=update) as command, patch.object(runtime, 'healthy', return_value=True):
            runtime.sync(c)
            runtime.sync(c)
        command.assert_called_once()
        self.assertEqual(state['Spec']['Labels'][label],
                         '(Host(`market.example.org`) && PathPrefix(`/api/v1/catalog/`)) || '
                         '(Host(`market.example.org`) && (Path(`/api/v1/favorites`) || PathPrefix(`/api/v1/favorites/`)))')

    def test_commerce_uses_only_swarm_network_labels(self):
        stack = Path(__file__).parents[1] / 'infra' / 'commerce-stack.yml'
        content = stack.read_text()
        self.assertIn('traefik.swarm.network=traefik-public', content)
        self.assertNotIn('traefik.docker.', content)

    def test_gateway_environment_and_swarm_network_labels(self):
        c = config()
        gateway = runtime.service_environments(c)['gateway']
        self.assertEqual(gateway['SERVER_PORT'], '8080')
        self.assertEqual(gateway['GATEWAY_AUTH_BASE_URL'], 'http://auth:8081')
        self.assertEqual(gateway['GATEWAY_CATALOG_BASE_URL'], 'http://catalog:8083')
        self.assertEqual(gateway['GATEWAY_MEDIA_BASE_URL'], 'http://media:8082')
        self.assertEqual(gateway['GATEWAY_COMMERCE_BASE_URL'], 'http://commerce:8084')
        self.assertEqual(gateway['GATEWAY_CORS_ALLOWED_ORIGINS'], 'https://' + c['APP_DOMAIN'])
        stack = Path(__file__).parents[1] / 'infra' / 'gateway-stack.yml'
        content = stack.read_text()
        self.assertIn('traefik.swarm.network=traefik-public', content)
        self.assertNotIn('traefik.docker.', content)

    def test_missing_secret_fails_without_exposing_other_values(self):
        values = config()
        del values['AUTH_JWT_SECRET']
        with self.assertRaisesRegex(runtime.ConfigError, 'AUTH_JWT_SECRET') as error:
            runtime.validate(values)
        self.assertNotIn(values['POSTGRES_PASSWORD'], str(error.exception))

    def test_rejects_urls_in_domain_and_multiline_values(self):
        for key, value in [('APP_DOMAIN', 'https://market.example.org'), ('POSTGRES_PASSWORD', 'abc\nDEF=bad')]:
            with self.subTest(key=key), self.assertRaises(runtime.ConfigError):
                runtime.validate({**config(), key: value})

    def test_env_preserves_image_pins_and_quotes_shell_metacharacters(self):
        password = "' $HOME $(touch should-not-exist) `whoami` # ! " + chr(92)
        with tempfile.TemporaryDirectory() as temporary:
            path = Path(temporary) / '.env'
            path.write_text('AUTH_IMAGE=ghcr.io/example/auth@sha256:abc\nPOSTGRES_PASSWORD=old\n')
            runtime.write_env(path, {'POSTGRES_PASSWORD': password})
            result = subprocess.run(['bash', '-c', 'set -a; source "$1"; python3 -c \'import os,json; print(json.dumps(os.environ["POSTGRES_PASSWORD"]))\'', 'test', str(path)], cwd=temporary, text=True, capture_output=True, check=True)
            self.assertEqual(json.loads(result.stdout), password)
            self.assertFalse((Path(temporary) / 'should-not-exist').exists())
            self.assertIn('AUTH_IMAGE=ghcr.io/example/auth@sha256:abc', path.read_text())
            self.assertEqual(stat.S_IMODE(path.stat().st_mode), 0o600)

    def test_database_rotation_is_rejected_before_writing_files(self):
        c = config()
        current = service({key: c[key] for key in ('POSTGRES_USER', 'POSTGRES_DB', 'POSTGRES_PASSWORD')})
        with tempfile.TemporaryDirectory() as temporary, patch.object(runtime, 'inspect_service', return_value=current):
            with self.assertRaisesRegex(runtime.ConfigError, 'POSTGRES_PASSWORD'):
                runtime.stage({**c, 'POSTGRES_PASSWORD': 'different'}, Path(temporary))
            self.assertEqual(list(Path(temporary).iterdir()), [])

    def test_runtime_changes_apply_without_an_image_update(self):
        c = config()
        before = service({'BACKEND_URL': 'http://old:8080'}, {'traefik.http.routers.front.rule': 'Host(`old.example.org`)'})
        after = copy.deepcopy(before)
        calls = []

        def inspect(name):
            return after if name == 'marketplace_frontend' else None

        def run(args, **kwargs):
            calls.append(args)
            after['Spec']['TaskTemplate']['ContainerSpec']['Env'] = ['BACKEND_URL=' + c['BACKEND_URL']]
            after['Spec']['Labels']['traefik.http.routers.front.rule'] = 'Host(`market.example.org`)'
            return subprocess.CompletedProcess(args, 0, '', '')

        with patch.object(runtime, 'inspect_service', side_effect=inspect), patch.object(runtime.subprocess, 'run', side_effect=run), patch.object(runtime, 'healthy', return_value=True):
            runtime.sync(c)
        self.assertEqual(len(calls), 1)
        self.assertIn('--env-add', calls[0])
        self.assertIn('--label-add', calls[0])
        self.assertNotIn('--image', calls[0])

    def test_unchanged_runtime_does_not_restart_services(self):
        c = config()
        state = service({'BACKEND_URL': c['BACKEND_URL']})
        with patch.object(runtime, 'inspect_service', side_effect=lambda name: state if name == 'marketplace_frontend' else None), patch.object(runtime.subprocess, 'run') as command:
            runtime.sync(c)
        command.assert_not_called()

    def test_pack_masks_payload_and_writes_only_github_environment_file(self):
        c = config()
        with tempfile.TemporaryDirectory() as temporary:
            env_file = Path(temporary) / 'github-env'
            with patch.dict(os.environ, {**c, 'GITHUB_ENV': str(env_file)}, clear=True), contextlib.redirect_stdout(io.StringIO()) as output:
                runtime.pack()
            data = dict(line.split('=', 1) for line in env_file.read_text().splitlines())
            self.assertEqual(json.loads(base64.b64decode(data['RUNTIME_CONFIG_B64'])), c)
            self.assertIn('::add-mask::' + data['RUNTIME_CONFIG_B64'], output.getvalue())
            self.assertNotIn(c['POSTGRES_PASSWORD'], output.getvalue())


if __name__ == '__main__':
    unittest.main()
