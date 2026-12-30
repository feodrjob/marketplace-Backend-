#!/usr/bin/env python3
"""Validate GitHub configuration, persist it safely, and update runtime services."""
import base64
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import sys
import tempfile
import time

DEFAULTS = {
    'POSTGRES_USER': 'marketplace', 'POSTGRES_DB': 'marketplace',
    'MINIO_ROOT_USER': 'marketplacemedia', 'BACKEND_URL': 'http://auth:8081',
    'POSTHOG_HOST': 'https://eu.i.posthog.com',
}
OPTIONAL = ('POSTHOG_PROJECT_KEY',)
REQUIRED = ('APP_DOMAIN', 'POSTGRES_PASSWORD', 'AUTH_JWT_SECRET',
            'MINIO_ROOT_PASSWORD', 'MEDIA_CATALOG_INTERNAL_TOKEN', 'CATALOG_COMMERCE_INTERNAL_TOKEN')
KEYS = set(DEFAULTS) | set(REQUIRED) | set(OPTIONAL)
MEDIA_KEYS = {'MINIO_ROOT_USER', 'MINIO_ROOT_PASSWORD', 'MEDIA_CATALOG_INTERNAL_TOKEN'}
CATALOG_ROUTER_RULE = 'traefik.http.routers.marketplace-catalog.rule'
FAVORITES_MATCHERS = 'Path(`/api/v1/favorites`) || PathPrefix(`/api/v1/favorites/`)'


class ConfigError(Exception):
    pass


def validate(source):
    config = {key: source.get(key) or DEFAULTS.get(key, '') for key in KEYS}
    for key, value in config.items():
        if not isinstance(value, str) or any(c in value for c in '\r\n\0'):
            raise ConfigError(f'{key}: required single-line value is missing or invalid')
        if key not in OPTIONAL and not value:
            raise ConfigError(f'{key}: required single-line value is missing or invalid')
    if not re.fullmatch(r'(?=.{1,253}$)[a-zA-Z0-9](?:[a-zA-Z0-9.-]*[a-zA-Z0-9])?', config['APP_DOMAIN']):
        raise ConfigError('APP_DOMAIN: use a hostname without scheme, path or port')
    for key in ('POSTGRES_USER', 'POSTGRES_DB'):
        if not re.fullmatch(r'[a-zA-Z_][a-zA-Z0-9_]{0,62}', config[key]):
            raise ConfigError(f'{key}: use a PostgreSQL identifier')
    for key in ('AUTH_JWT_SECRET', 'MEDIA_CATALOG_INTERNAL_TOKEN', 'CATALOG_COMMERCE_INTERNAL_TOKEN'):
        if len(config[key].encode()) < 32:
            raise ConfigError(f'{key}: at least 32 bytes are required')
    if not re.fullmatch(r'https?://[^\s]+', config['BACKEND_URL']):
        raise ConfigError('BACKEND_URL: use an HTTP URL')
    return config


def inspect_service(name):
    result = subprocess.run(['docker', 'service', 'inspect', name], capture_output=True, text=True)
    if result.returncode:
        if 'no such service' in result.stderr.lower():
            return None
        raise ConfigError(f'{name}: cannot inspect Docker service')
    return json.loads(result.stdout)[0]


def container_env(service):
    values = service['Spec']['TaskTemplate']['ContainerSpec'].get('Env', [])
    return dict(value.split('=', 1) for value in values)


def write_env(path, config):
    content = path.read_text() if path.exists() else ''
    for key, value in sorted(config.items()):
        line = key + '=' + shlex.quote(value)
        pattern = r'^' + re.escape(key) + r'=.*$'
        if re.search(pattern, content, re.M):
            content = re.sub(pattern, lambda _: line, content, flags=re.M)
        else:
            content = content.rstrip('\n') + '\n' + line + '\n'
    fd, temporary = tempfile.mkstemp(prefix=path.name + '.', dir=path.parent)
    try:
        os.fchmod(fd, 0o600)
        with os.fdopen(fd, 'w') as stream:
            stream.write(content.lstrip('\n'))
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(temporary, path)
    finally:
        if os.path.exists(temporary):
            os.unlink(temporary)


def stage(config, directory):
    postgres = inspect_service('marketplace_postgres')
    if postgres:
        current = container_env(postgres)
        for key in ('POSTGRES_USER', 'POSTGRES_DB', 'POSTGRES_PASSWORD'):
            if current.get(key) != config[key]:
                raise ConfigError(f'{key}: differs from the provisioned database; rotate database credentials explicitly first')
    write_env(directory / '.env', {k: v for k, v in config.items() if k not in MEDIA_KEYS})
    write_env(directory / '.media.env', {k: v for k, v in config.items() if k in MEDIA_KEYS})


def service_environments(c):
    database = {
        'SPRING_DATASOURCE_URL': f"jdbc:postgresql://postgres:5432/{c['POSTGRES_DB']}",
        'SPRING_DATASOURCE_USERNAME': c['POSTGRES_USER'],
        'SPRING_DATASOURCE_PASSWORD': c['POSTGRES_PASSWORD'],
        'AUTH_JWT_SECRET': c['AUTH_JWT_SECRET'],
    }
    return {
        'postgres': {key: c[key] for key in ('POSTGRES_USER', 'POSTGRES_DB', 'POSTGRES_PASSWORD')},
        'auth': {**database,
                 'AUTH_COMMERCE_BASE_URL': 'http://commerce:8084',
                 'CATALOG_COMMERCE_INTERNAL_TOKEN': c['CATALOG_COMMERCE_INTERNAL_TOKEN']},
        'catalog': {**database,
                    'SPRING_DATASOURCE_URL': database['SPRING_DATASOURCE_URL'] + '?currentSchema=catalog,public',
                    'CATALOG_AUTH_BASE_URL': 'http://auth:8081',
                    'CATALOG_MEDIA_BASE_URL': 'http://media:8082',
                    'MEDIA_CATALOG_INTERNAL_TOKEN': c['MEDIA_CATALOG_INTERNAL_TOKEN'],
                    'CATALOG_COMMERCE_BASE_URL': 'http://commerce:8084',
                    'CATALOG_COMMERCE_INTERNAL_TOKEN': c['CATALOG_COMMERCE_INTERNAL_TOKEN']},
        'commerce': {**database,
                     'SPRING_DATASOURCE_URL': database['SPRING_DATASOURCE_URL'] + '?currentSchema=commerce,public',
                     'COMMERCE_CATALOG_BASE_URL': 'http://catalog:8083',
                     'CATALOG_COMMERCE_INTERNAL_TOKEN': c['CATALOG_COMMERCE_INTERNAL_TOKEN'],
                     'COMMERCE_CORS_ALLOWED_ORIGINS': 'https://' + c['APP_DOMAIN'],
                     'POSTHOG_PROJECT_KEY': c['POSTHOG_PROJECT_KEY'],
                     'POSTHOG_HOST': c['POSTHOG_HOST'],
                     'SERVER_FORWARD_HEADERS_STRATEGY': 'framework'},
        'minio': {'MINIO_ROOT_USER': c['MINIO_ROOT_USER'], 'MINIO_ROOT_PASSWORD': c['MINIO_ROOT_PASSWORD'],
                  'MINIO_API_CORS_ALLOW_ORIGIN': 'https://' + c['APP_DOMAIN']},
        'media': {**database, 'MEDIA_S3_ENDPOINT': 'http://minio:9000',
                  'MEDIA_S3_PUBLIC_ENDPOINT': 'https://s3.' + c['APP_DOMAIN'],
                  'MEDIA_S3_ACCESS_KEY': c['MINIO_ROOT_USER'], 'MEDIA_S3_SECRET_KEY': c['MINIO_ROOT_PASSWORD'],
                  'MEDIA_CORS_ALLOWED_ORIGINS': 'https://' + c['APP_DOMAIN'],
                  'MEDIA_CATALOG_INTERNAL_TOKEN': c['MEDIA_CATALOG_INTERNAL_TOKEN']},
        'gateway': {'SERVER_PORT': '8080',
                    'GATEWAY_AUTH_BASE_URL': 'http://auth:8081',
                    'GATEWAY_CATALOG_BASE_URL': 'http://catalog:8083',
                    'GATEWAY_MEDIA_BASE_URL': 'http://media:8082',
                    'GATEWAY_COMMERCE_BASE_URL': 'http://commerce:8084',
                    'GATEWAY_CORS_ALLOWED_ORIGINS': 'https://' + c['APP_DOMAIN']},
        'frontend': {'BACKEND_URL': c['BACKEND_URL']},
    }


def healthy(name):
    for _ in range(48):
        result = subprocess.run(['docker', 'ps', '-q', '--filter', 'label=com.docker.swarm.service.name=' + name], capture_output=True, text=True)
        ids = result.stdout.split()
        if ids:
            result = subprocess.run(['docker', 'inspect', ids[0], '--format', '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}'], capture_output=True, text=True)
            if result.returncode == 0 and result.stdout.strip() == 'healthy':
                return True
        time.sleep(5)
    return False


def sync(config):
    for short_name, wanted in service_environments(config).items():
        name = 'marketplace_' + short_name
        before = inspect_service(name)
        if before is None:
            continue
        current = container_env(before)
        labels = before['Spec'].get('Labels', {})
        domain = ('s3.' if short_name == 'minio' else '') + config['APP_DOMAIN']
        wanted_labels = {
            key: re.sub(r'Host\(`[^`]+`\)', lambda _: f'Host(`{domain}`)', value)
            for key, value in labels.items()
            if key.startswith('traefik.http.routers.') and key.endswith('.rule')
        }
        if short_name == 'catalog' and CATALOG_ROUTER_RULE in wanted_labels:
            rule = wanted_labels[CATALOG_ROUTER_RULE]
            if FAVORITES_MATCHERS not in rule:
                wanted_labels[CATALOG_ROUTER_RULE] = f'({rule}) || (Host(`{domain}`) && ({FAVORITES_MATCHERS}))'
        env_changes = {k: v for k, v in wanted.items() if current.get(k) != v}
        label_changes = {k: v for k, v in wanted_labels.items() if labels.get(k) != v}
        if not env_changes and not label_changes:
            continue
        args = ['docker', 'service', 'update', '--no-resolve-image', '--detach=false']
        for key, value in env_changes.items():
            args.extend(['--env-add', key + '=' + value])
        for key, value in label_changes.items():
            args.extend(['--label-add', key + '=' + value])
        result = subprocess.run(args + [name], capture_output=True, text=True)
        after = inspect_service(name)
        applied = after is not None and all(container_env(after).get(k) == v for k, v in wanted.items())
        applied = applied and all(after['Spec'].get('Labels', {}).get(k) == v for k, v in wanted_labels.items())
        if result.returncode or not applied or not healthy(name):
            # Do not undo a previous release when Docker already restored the old config.
            if after and (container_env(after) != current or after['Spec'].get('Labels', {}) != labels):
                subprocess.run(['docker', 'service', 'rollback', '--detach=false', name], capture_output=True)
            raise ConfigError(f'{name}: runtime configuration update failed')
        print(f'{name}: runtime configuration updated')


def verify_routing(config):
    domain = config['APP_DOMAIN']
    routes = {
        '/api/v1/cart': 'Commerce',
        '/api/v1/wallet': 'Commerce',
        '/api/v1/orders': 'Commerce',
        '/api/v1/favorites': 'Catalog',
        '/api/v1/favorites/ids': 'Catalog',
    }
    for path, service in routes.items():
        for attempt in range(12):
            response = subprocess.run([
                'curl', '--silent', '--show-error', '--max-time', '10',
                '--resolve', domain + ':443:127.0.0.1',
                '--header', 'Origin: https://' + domain,
                '--write-out', '\n%{http_code}', 'https://' + domain + path,
            ], capture_output=True, text=True)
            if response.returncode == 0:
                body, _, status = response.stdout.rpartition('\n')
                try:
                    problem = json.loads(body)
                except ValueError:
                    problem = {}
                # Auth's fallback also returns 401 with a different detail.
                if status == '401' and isinstance(problem, dict) and problem.get('detail') == 'Access token required':
                    break
            if attempt == 11:
                raise ConfigError(f'{path}: HTTPS route did not reach {service}')
            time.sleep(5)
        print(f'{path}: {service} HTTPS routing verified')


def pack():
    config = validate(os.environ)
    payload = base64.b64encode(json.dumps(config).encode()).decode()
    helper = base64.b64encode(Path(__file__).read_bytes()).decode()
    print('::add-mask::' + payload)
    with open(os.environ['GITHUB_ENV'], 'a') as stream:
        stream.write('RUNTIME_CONFIG_B64=' + payload + '\nRUNTIME_HELPER_B64=' + helper + '\n')
    print('Runtime configuration validated; secrets will be used only during deployment')


def main():
    if sys.argv[1] == 'pack':
        pack()
        return
    payload = json.loads(base64.b64decode(os.environ['RUNTIME_CONFIG_B64'], validate=True))
    if not isinstance(payload, dict) or set(payload) != KEYS:
        raise ConfigError('Unexpected runtime configuration keys')
    config = validate(payload)
    if sys.argv[1] == 'stage':
        stage(config, Path.cwd())
    elif sys.argv[1] == 'sync':
        sync(config)
    elif sys.argv[1] == 'verify-routing':
        verify_routing(config)
    else:
        raise ConfigError('Unknown command')


if __name__ == '__main__':
    try:
        main()
    except (ConfigError, ValueError, KeyError) as error:
        print('Configuration error: ' + str(error), file=sys.stderr)
        sys.exit(1)
