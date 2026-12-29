# Мониторинг Docker Swarm и Traefik (`MAR-128`)

Для базового мониторинга на одной ВМ используются два лёгких инструмента (~50–100 MB RAM суммарно):

1. **Portainer CE** (`infra/portainer-stack.yml`) — веб-интерфейс для Docker Swarm: статусы сервисов, логи, CPU/RAM, тома, сети и учётки команды с ролями (включая read-only).
2. **Traefik UI (Dashboard)** (`infra/traefik-stack.yml` + `infra/traefik/traefik.yml`) — встроенная панель роутов, сервисов, middleware и TLS-сертификатов, обязательно закрытая **BasicAuth**.

## 1. Локальная проверка

```bash
docker compose -f infra/monitoring-local.yml up -d
# Traefik Dashboard (BasicAuth: admin / admin123 — только для локального теста)
curl -sS -o /dev/null -w '%{http_code}\n' http://127.0.0.1:8090/dashboard/
curl -sS -o /dev/null -w '%{http_code}\n' -u admin:admin123 http://127.0.0.1:8090/dashboard/
# Portainer CE
curl -sS -o /dev/null -w '%{http_code}\n' http://127.0.0.1:9009/
# Остановка и очистка
docker compose -f infra/monitoring-local.yml down -v
```

## 2. Деплой в production (Swarm)

> Пароли и `htpasswd`-хеши **никогда не коммитятся в Git**.

1. На ВМ сгенерируйте хеш для `TRAEFIK_DASHBOARD_USERS` и сохраните в `/opt/marketplace/.env` в **одинарных кавычках** (чтобы `bash` не раскрывал `$` при `source`):
   ```bash
   sudo apt-get install -y apache2-utils   # если нет htpasswd
   TRAEFIK_PASS=$(openssl rand -hex 16)
   echo "Сохраните пароль в менеджер паролей: $TRAEFIK_PASS"
   HASH=$(htpasswd -nbB admin "$TRAEFIK_PASS")
   sed -i '/^TRAEFIK_DASHBOARD_USERS=/d' /opt/marketplace/.env
   printf "TRAEFIK_DASHBOARD_USERS='%s'\n" "$HASH" >> /opt/marketplace/.env
   ```

2. Скопируйте обновлённые `infra/traefik/traefik.yml`, `infra/traefik-stack.yml` и `infra/portainer-stack.yml` в `/opt/marketplace/infra/`.

3. Примените стеки:
   ```bash
   set -a; source /opt/marketplace/.env; set +a
   docker stack deploy --detach=false -c /opt/marketplace/infra/traefik-stack.yml traefik
   docker stack deploy --detach=false -c /opt/marketplace/infra/portainer-stack.yml portainer
   ```

4. Проверьте и инициализируйте:
   - `https://traefik.<APP_DOMAIN>/dashboard/` — должен запросить BasicAuth (без авторизации `401`).
   - `https://portainer.<APP_DOMAIN>` — возьмите одноразовый `setup_token` из логов:
     ```bash
     docker service logs portainer_portainer 2>&1 | grep setup_token
     ```
     **Сразу** (в течение 5 минут после старта) создайте admin-учётку; при таймауте выполните `docker service update --force portainer_portainer`.

## 3. Учётные записи и права в Portainer

Перейдите в **Users → Add user** (только под `Administrator`):
- **Обычный / админ-аккаунт (для DevOps):** роль `Administrator` — полный доступ к Swarm, рестартам, переменным окружения и консоли контейнеров.
- **Аккаунт на чтение (для команды и SRE):** создайте пользователя как **Standard user**, затем откройте **Environments → local → Manage access**, выберите нужного пользователя и назначьте роль **`Read-only User`** (или **`Helpdesk`**, если нужен доступ к логам и просмотру контейнеров без изменения стеков и exec).

## 4. Безопасность и память

- **Секреты:** в Git нет продакшн-паролей — `TRAEFIK_DASHBOARD_USERS` задаётся только в `/opt/marketplace/.env` на ВМ.
- **Traefik UI:** `api.insecure: false` (порт `8080` не открыт), дашборд доступен только по HTTPS через BasicAuth, `/var/run/docker.sock` смонтирован в Traefik в режиме `:ro`.
- **Portainer:** лимит памяти `256M` (фактически потребляет ~20–100 MB), данные и учётки хранятся в Docker-томе `portainer_data`.
- **Важно:** `/var/run/docker.sock` у Portainer подключён на запись (для управления Swarm), поэтому роль `Administrator` давайте только тем, кому доверяете `root`-доступ к ВМ.
