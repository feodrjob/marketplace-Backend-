# Переменные окружения и GitHub

Образы backend собираются без production-секретов. GitHub передаёт секреты только
в job Deploy, который применяет их к контейнерам на VPS. Frontend получает при
сборке только публичный `VITE_API_URL`; пользователь браузера может увидеть его.

## Где заполнять

Для каждого репозитория: Settings → Environments → production → Environment
secrets / Environment variables. Существующие Repository Secrets/Variables также
доступны job Deploy; одноимённые значения environment имеют приоритет.

`VITE_API_URL` для frontend задаётся в **Settings → Secrets and variables → Actions
→ Variables** на уровне репозитория: job Build не использует environment production.

## Secrets

| Имя | Репозиторий | Значение |
| --- | --- | --- |
| `DEPLOY_SSH_KEY` | Оба | Приватный ключ для пользователя `DEPLOY_USER`; соответствующий публичный ключ должен быть в его authorized_keys |
| `DEPLOY_SSH_PASSPHRASE` | Оба | Только если приватный SSH-ключ защищён passphrase; иначе не задавать |
| `POSTGRES_PASSWORD` | Backend | Текущий пароль уже созданной PostgreSQL |
| `AUTH_JWT_SECRET` | Backend | Текущий ключ подписи JWT, минимум 32 байта |
| `MINIO_ROOT_PASSWORD` | Backend | Текущий пароль MinIO |
| `MEDIA_CATALOG_INTERNAL_TOKEN` | Backend | Текущий общий токен media/catalog, минимум 32 байта |
| `CATALOG_COMMERCE_INTERNAL_TOKEN` | Backend | Общий токен catalog/commerce, минимум 32 байта; генерируется один раз |

`GITHUB_TOKEN` выдаёт GitHub автоматически, вручную создавать его не нужно.
Отдельный GHCR-токен не нужен для публичных пакетов проекта. Для приватных пакетов
на VPS нужна отдельная авторизация registry с правом чтения пакетов.

На уже настроенном VPS значения приложения находятся в `/opt/marketplace/.env`
и `/opt/marketplace/.media.env`. При заполнении GitHub перенести **эти же значения**.
Новый случайный POSTGRES_PASSWORD не меняет пароль в существующей базе.
Deploy останавливается при несовпадении POSTGRES_USER/POSTGRES_DB/POSTGRES_PASSWORD;
смена реквизитов БД выполняется отдельно. Изменение AUTH_JWT_SECRET завершит
действительность прежних access-токенов.

## Variables

| Имя | Репозиторий | Значение для нового VPS / default |
| --- | --- | --- |
| `DEPLOY_HOST` | Оба | `87.251.86.113`, обязательно |
| `DEPLOY_USER` | Оба | `krefature`, обязательно |
| `DEPLOY_HOST_FINGERPRINT` | Оба | `SHA256:EL+0NY7iPq4Jtj1cjTIImfnQwYUDfKWE6dskhODUCiA`, обязательно; ECDSA host key для SSH-action |
| `APP_DOMAIN` | Оба | `87.251.86.113.nip.io`, обязательно, без https:// и слэша |
| `DEPLOY_PORT` | Оба | `22`, можно не задавать |
| `DEPLOY_PATH` | Оба | `/opt/marketplace`, можно не задавать; абсолютный путь без пробелов |
| `POSTGRES_USER` | Backend | `marketplace`, можно не задавать |
| `POSTGRES_DB` | Backend | `marketplace`, можно не задавать |
| `MINIO_ROOT_USER` | Backend | `marketplacemedia`, можно не задавать |
| `BACKEND_URL` | Backend | `http://auth:8081`, upstream nginx, можно не задавать |
| `VITE_API_URL` | Frontend, Repository Variable | `/api/v1`, можно не задавать |

При другой базе/user/storage нужно указать фактические значения вместо defaults.
Одинаковые `APP_DOMAIN` в двух репозиториях нужны для маршрутов и HTTPS-проверок.
Для смены домена он должен заранее указывать на VPS, включая `s3.<APP_DOMAIN>`.

## Как применяются значения

1. Deploy проверяет обязательные значения до подключения к VPS.
2. Backend валидирует runtime-параметры, упаковывает их в JSON/base64 и маскирует
   payload в логах Actions. Base64 служит сериализацией, не шифрованием.
3. Payload передаётся по SSH. На VPS под общим с frontend lock обновляются `.env`
   и `.media.env` с правами 0600. Закреплённые версии образов сохраняются.
4. После загрузки/обновления релизных образов Deploy отдельно обновляет изменённые
   runtime ENV и Host-правила Traefik у существующих сервисов. Проверяет healthcheck,
   при сбое пытается вернуть предыдущую конфигурацию сервиса.
5. Проверка исходников не пропускает конфигурационные изменения: новые значения
   применяются и при неизменных образах. Если ENV не менялись, лишнего рестарта нет.

Сервисы, сети, volumes и Traefik должны быть созданы при первоначальной подготовке
VPS. Обычный Deploy не устанавливает Docker и не создаёт базовый стек с нуля.
Для применения только новых значений повторить успешный Backend Deploy из Actions;
при новом frontend VITE_API_URL нужен повторный Build из main.

Секреты остаются доступны администраторам Docker через конфигурацию контейнеров;
их нет в frontend-бандле, build args, слоях собираемых образов или Git.

## Что остаётся кодом

Версии Docker-образов, API-маршруты, имена сервисов внутри Docker, внутренние порты
и healthchecks — часть инфраструктурной схемы. Их не нужно дублировать в GitHub
Variables. В CI оставлен отдельный тестовый пароль `ci-password`: он относится
к временной тестовой БД и не используется в production.

Для локальной разработки frontend использует `.env.example`: `DEV_*` задают
адреса dev proxy и не попадают в браузер. `.env*` с реальными значениями исключены
из Git и Docker build context.

## Проверки локально

```bash
python3 -m unittest discover -s deploy -p 'test_runtime_config.py'
bash -n deploy/deploy-backend.sh
```
