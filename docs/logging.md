# Логи Docker: ограничение размера и очистка ротированных файлов

## Что настроено

По умолчанию Docker пишет stdout/stderr в `json-file` без ограничения размера.
Во все compose-файлы добавлен общий лимит:

```yaml
x-logging: &logging-limits
  driver: json-file
  options:
    max-size: "50m"
    max-file: "5"
```

Он подключён к каждому сервису через `logging: *logging-limits`.

Максимум на контейнер — **250 МиБ** (50 МиБ × 5 файлов). Для ~10 контейнеров
это до ~2,5 ГиБ на стенд.

Файлы:

- `docker-compose.yaml` — локальный полный стек;
- `docker-compose.dev.yaml` — dev-стек;
- `docker/docker-compose.prod.yaml` — prod, workflow `deploy-prod` доставляет его сам.

## Ограничение по возрасту

`json-file` умеет ограничивать только **размер** (`max-size`, `max-file`), но не возраст.

Скрипт `docker/scripts/cleanup-docker-logs.sh` раз в сутки удаляет **только
ротированные** файлы (`*-json.log.1`, `*-json.log.2`, ...), которым больше 60 дней.

Активный файл `*-json.log` не удаляется: в него пишет контейнер. Поэтому:

- размер логов ограничен сверху;
- 60 дней — срок хранения **ротированных** файлов;
- если контейнер пишет мало и файл не ротируется, в активном логе могут остаться
  записи старше 60 дней.

Это не жёсткая гарантия «ни одной записи старше 60 дней». Если такая гарантия
нужна, требуется отдельная пересылка логов или age-based ротация (`logrotate`
и т.п.), а не только `json-file`.

## Очистка на сервере

Скрипт выбирает контейнеры только указанных Compose-проектов по label
`com.docker.compose.project` и не трогает чужие контейнеры на общем хосте.

По умолчанию проекты:

```text
track-me-dev track-me-prod
```

Если названия другие, задайте их через `TRACKME_COMPOSE_PROJECTS`.

Установка:

```bash
sudo install -m 0755 docker/scripts/cleanup-docker-logs.sh /etc/cron.daily/trackme-docker-logs
```

Сначала проверка без удаления:

```bash
sudo DRY_RUN=1 /etc/cron.daily/trackme-docker-logs
```

Затем обычный запуск:

```bash
sudo /etc/cron.daily/trackme-docker-logs
```

### Постоянная настройка cron

Чтобы параметры действовали при **каждом** ежедневном запуске, создайте конфиг:

```bash
sudo tee /etc/trackme-docker-logs.conf >/dev/null <<'EOF'
LOG_RETENTION_DAYS=90
TRACKME_COMPOSE_PROJECTS="track-me-dev track-me-prod"
EOF

sudo chown root:root /etc/trackme-docker-logs.conf
sudo chmod 0644 /etc/trackme-docker-logs.conf
```

Скрипт читает этот файл при каждом запуске. Переменные, переданные вручную,
имеют приоритет над конфигом.

### Разовый запуск

Команда ниже меняет срок хранения только на **один текущий запуск** и не
сохраняет его для cron:

```bash
sudo LOG_RETENTION_DAYS=90 /etc/cron.daily/trackme-docker-logs
```

Постоянно менять параметры нужно через `/etc/trackme-docker-logs.conf`.

Если cron запускается не от root, Docker CLI должен быть доступен этому
пользователю, а каталог `/var/lib/docker/containers` — доступен для чтения/записи.

## Применение лимитов

### Prod

Compose-файл доставляется workflow `deploy-prod` при следующем релизе/деплое.
После обновления контейнеры пересоздаются, и лимиты начинают действовать.

Проверка:

```bash
cd ~/track-me-prod
compose() { docker compose -p track-me-prod --project-directory . -f docker/docker-compose.prod.yaml "$@"; }
docker inspect --format '{{.Name}} {{.HostConfig.LogConfig.Type}} {{json .HostConfig.LogConfig.Config}}' $(compose ps -q)
```

Ожидается:

```json
{"max-file":"5","max-size":"50m"}
```

### Dev

`deploy-dev` **не** копирует compose-файл на сервер. Нужно обновить compose
в `~/track-me-dev` вручную и пересоздать контейнеры:

```bash
cd ~/track-me-dev
docker compose up -d --force-recreate
```

Проверка — аналогично prod.

## Если диск уже заполнен

Не обнуляйте активные `*-json.log` у работающих контейнеров: Docker продолжит
писать в тот же открытый файл, и место может не освободиться.

Остановите нужный стек, убедитесь, что все его контейнеры остановлены, и только
после этого обнуляйте их активные логи. При любой ошибке останова или обнуления
не запускайте стек, пока не разберётесь: иначе можно потерять диагностику или
оставить систему с переполненным диском.

## Диагностика

```bash
df -h /
docker system df -v
du -sh /var/lib/docker/containers
```

Если логи растут быстро, проверьте уровень логирования: в профиле
`docker-local` у backend / meeting-service / SSO включён
`org.springframework.security: trace`. Для постоянного стенда разумнее `info`.
