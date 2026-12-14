#!/bin/sh
# Удаляет только уже ротированные JSON-логи Docker (*-json.log.1, *.2, ...).
#
# Активный *-json.log не удаляется: в него пишет контейнер, а его размер
# ограничивается через max-size/max-file в compose. Поэтому 60 дней — это
# срок хранения ротированных файлов, а не гарантия возраста всех записей:
# при малом объёме записи старше 60 дней могут оставаться в активном файле.
#
# Скрипт не трогает чужие контейнеры: он выбирает контейнеры только указанных
# Compose-проектов по label com.docker.compose.project.
#
# Установка (от root):
#   install -m 0755 docker/scripts/cleanup-docker-logs.sh /etc/cron.daily/trackme-docker-logs
#
# Переменные:
#   LOG_RETENTION_DAYS       срок хранения ротированных файлов (по умолчанию 60)
#   TRACKME_COMPOSE_PROJECTS проекты через пробел (по умолчанию track-me-dev track-me-prod)
#   DRY_RUN=1                только показать файлы, ничего не удалять
#
# Постоянная настройка (для запуска из cron):
#   /etc/trackme-docker-logs.conf
#
# В нём можно задать LOG_RETENTION_DAYS и TRACKME_COMPOSE_PROJECTS.
# Переменные, переданные при запуске, имеют приоритет над файлом.

set -eu

# Запоминаем значения из окружения, чтобы разовый запуск переопределял конфиг.
ENV_RETENTION_DAYS="${LOG_RETENTION_DAYS:-}"
ENV_PROJECTS="${TRACKME_COMPOSE_PROJECTS:-}"
CONFIG_FILE="${TRACKME_LOGS_CONFIG:-/etc/trackme-docker-logs.conf}"

if [ -r "${CONFIG_FILE}" ]; then
  . "${CONFIG_FILE}"
fi

CONFIG_RETENTION_DAYS="${LOG_RETENTION_DAYS:-}"
CONFIG_PROJECTS="${TRACKME_COMPOSE_PROJECTS:-}"

RETENTION_DAYS="${ENV_RETENTION_DAYS:-${CONFIG_RETENTION_DAYS:-60}}"
PROJECTS="${ENV_PROJECTS:-${CONFIG_PROJECTS:-track-me-dev track-me-prod}}"
DRY_RUN="${DRY_RUN:-0}"

case "${RETENTION_DAYS}" in
  ''|*[!0-9]*)
    echo "LOG_RETENTION_DAYS must be a non-negative integer" >&2
    exit 2
    ;;
esac

if ! command -v docker >/dev/null 2>&1; then
  echo "docker CLI is not available" >&2
  exit 1
fi

found_containers=0

for project in ${PROJECTS}; do
  ids=$(docker ps -aq --no-trunc --filter "label=com.docker.compose.project=${project}")
  for id in ${ids}; do
    found_containers=1
    log_dir="/var/lib/docker/containers/${id}"
    if [ ! -d "${log_dir}" ]; then
      echo "log directory not found for container ${id}" >&2
      exit 1
    fi
    if [ "${DRY_RUN}" = "1" ]; then
      find "${log_dir}" -maxdepth 1 -type f -name '*-json.log.*' \
        -mtime +"${RETENTION_DAYS}" -print
    else
      find "${log_dir}" -maxdepth 1 -type f -name '*-json.log.*' \
        -mtime +"${RETENTION_DAYS}" -print -delete
    fi
  done
done

if [ "${found_containers}" -eq 0 ]; then
  echo "No containers found for projects: ${PROJECTS}" >&2
  exit 1
fi
