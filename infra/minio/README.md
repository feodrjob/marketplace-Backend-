# Образ MinIO для Compose и интеграционных тестов

Готовый `minio/minio:RELEASE.2025-04-22T22-12-26Z` недоступен для скачивания
из Docker Hub. Наличие старого образа в локальном кеше не подтверждает возможность
запуска на чистом CI runner.

Dockerfile собирает официальный релиз `RELEASE.2025-10-15T17-29-55Z` из исходников.
Сборка своего контейнера описана в [инструкции к релизу MinIO](https://github.com/minio/minio/releases/tag/RELEASE.2025-10-15T17-29-55Z).
Go устанавливается внутри build-стадии; на компьютере разработчика нужен Docker.
В итоговом образе находятся сервер MinIO, CA-сертификаты и curl для healthcheck.

Compose использует этот Dockerfile при `docker compose up --build --wait`.
`MediaLayerIntegrationTest` автоматически собирает тот же Dockerfile через
Testcontainers `ImageFromDockerfile`, поэтому первый прогон тестов занимает дольше.
Веб-тесты Media не собирают и не запускают MinIO.

Проверка сборки без кеша:

```powershell
docker build --pull --no-cache -t marketplace-minio:release-2025-10-15 infra/minio
```

Проверка Media с реальным хранилищем:

```powershell
.\gradlew.bat :media:test
```
