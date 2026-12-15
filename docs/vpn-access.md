# Работа TrackMe через VPN

## Что было причиной сбоев

- Фронтенд, API и SSO жили на разных поддоменах (`trackme.`, `api.trackme.`, `sso.trackme.`).
  За VPN-расширениями/прокси и строгими фильтрами браузера это давало лишние DNS-зависимости,
  CORS-preflight, кросс-доменные cookie и блокировку части запросов.
- Шрифты Montserrat и Mulish подключались с `fonts.googleapis.com`, а форма обратной связи
  отправлялась во внешний `formspree.io`. При недоступности этих доменов через VPN страница
  могла зависать или выглядеть/работать некорректно.

## Что изменено

1. **Единый origin для SPA и API.** В prod host-nginx проксирует `/backend`, `/meeting`, `/sso`,
   `/oauth2`, `/login`, `/logout`, `/csrf` и `/session` напрямую в gateway (на dev/локально это
   делает frontend-nginx). В `.env.prod.example` (и в `.env` на стендах) задаётся:
   ```dotenv
   REACT_APP_BACKEND_URI=https://trackme.startup-poligon.com
   BACKEND_URI=https://trackme.startup-poligon.com
   SESSION_COOKIE_DOMAIN=
   ```
   Для dev — `https://trackme.test.startup-poligon.com` в обеих переменных.
   Cookie сессии становится host-only на основном домене, CORS для XHR больше не участвует.
2. **Шрифты лежат в образах** фронтенда и SSO (`src/fonts/*.woff2`,
   `services/trackme-sso/frontend/src/assets/fonts/*.woff2`), внешние `@import` удалены.
3. `api.trackme…` остаётся техническим алиасом gateway (для healthcheck/отладки), но в
   целевом режиме браузеру он больше не нужен: кнопки входа/регистрации SSO получают адрес
   gateway из runtime-конфига `/client/config.js` (`BACKEND_URI`) и ведут на основной домен.
   В совместимом режиме со старым frontend-образом `BACKEND_URI` равен `api.`, поэтому кнопки
   SSO используют `api.` — тогда этот домен тоже должен быть доступен из браузера.
4. **Форма обратной связи** отправляет отзыв на same-origin `/backend/feedback`, а gateway
   проксирует запрос на Formspree. Браузер пользователя больше не обращается к `formspree.io`,
   поэтому отправка отзыва не зависит от VPN-фильтров.

## Какие домены разрешить в VPN

Для обычного входа по логину/паролю и работы сервиса достаточно двух имён:

- `trackme.startup-poligon.com` — сайт, API, OAuth-callback;
- `sso.trackme.startup-poligon.com` — страница входа SSO (OIDC issuer).

Для входа через Google/Яндекс также нужны домены провайдеров
(`accounts.google.com`, `oauth.yandex.ru`, `login.yandex.ru` и их CDN), если VPN их не пропускает.

Для dev:

- `trackme.test.startup-poligon.com`;
- `sso.trackme.test.startup-poligon.com`.

Если VPN работает в режиме allowlist/split tunneling, добавьте эти домены и IP сервера
(`88.204.74.230`, порты 80/443). Если VPN блокирует сам основной домен — это ограничение
VPN-провайдера/корпоративной политики, его нужно ослабить на стороне VPN.

## Проверка после выкатки

```bash
# Главная и API на одном origin
curl -sf https://trackme.startup-poligon.com/ > /dev/null
curl -sf https://trackme.startup-poligon.com/csrf
curl -sf https://sso.trackme.startup-poligon.com/.well-known/openid-configuration
```

В браузере с включённым VPN (Chrome и Яндекс.Браузер):

1. Открыть `https://trackme.startup-poligon.com`, войти.
2. Создать команду, заполнить описание, сохранить.
3. Запланировать встречу и открыть её карточку.

Порядок выкатки: **до переключения URI обновите SSO** (образ с runtime-конфигом и меткой
`net.trackme.sso.runtime-config=true`) и frontend (образ с same-origin прокси), оставляя
`REACT_APP_BACKEND_URI`/`BACKEND_URI` на `api.` — так старый и новый образы совместимы.
Только после проверки обоих признаков переключите `.env` стенда на основной домен
(`REACT_APP_BACKEND_URI=https://trackme.startup-poligon.com`,
`BACKEND_URI=https://trackme.startup-poligon.com`) и перезапустите **весь** compose-проект
(`docker compose -p track-me-prod --project-directory . -f docker/docker-compose.prod.yaml up -d`
в `~/track-me-prod`; на dev это делают workflow). Если SSO ещё старый, его кнопка Яндекса ведёт
на `api.` и после переключения `BACKEND_URI` получит несовпадающий callback — не переключайте URI
до обновления SSO. В OAuth-приложениях Google/Yandex нужны SSO-callback
`https://sso.trackme.startup-poligon.com/login/oauth2/code/{google,yandex}` (или значения
`GOOGLE_REDIRECT_URI`/`YANDEX_REDIRECT_URI`, если они переопределены); для прямого входа через
gateway — также `https://trackme.startup-poligon.com/login/oauth2/code/{google,yandex}`.
На dev оба workflow (`track-me-frontend/deploy-dev.yml` и `track-me/deploy-dev.yml`) делают это
автоматически: проверяют образ фронтенда на наличие same-origin прокси и SSO на поддержку
runtime-конфига (`net.trackme.sso.runtime-config=true`), атомарно записывают согласованную пару
URI в `.env`, а после запуска контейнеров подтверждают публичный HTTPS-маршрут, CSRF, OAuth-редирект,
возврат через `/login/oauth2/code/track-me-client` и runtime-адрес gateway для кнопок Яндекса
по основному домену (или совместимый `api.`-режим для старой пары образов). При ошибке публичной
или локальной проверки workflow возвращает прежний `.env` и образы и перезапускает контейнеры.
Состояние перехода хранится в `~/track-me-dev/.deploy-state` (резервный `.env` и ID образов) до
завершения обеих проверок; если процесс был убит принудительно, следующий запуск сначала
восстанавливает это состояние. Если прежние `.env`, образы и локальные сервисы восстановлены, но
публичная проверка восстановленного маршрута всё ещё не проходит, снимок архивируется в
`.deploy-state.recovered.<timestamp>` (не удаляется), а выкладка нового релиза продолжается.
Значения `IMAGE_REPO`/`IMAGE_TAG`/`FRONTEND_IMAGE` из SSH-окружения не используются Compose для
подстановки — источником служит только `.env`, а после отката дополнительно сверяются ID
работающих контейнеров со снимком.

В prod host-nginx маршрутизирует API/сессионные пути напрямую в gateway, поэтому cookie сессии
не проходит через контейнер статики; если используется проксирование через frontend-nginx,
образ фронтенда должен рассматриваться как компонент, обрабатывающий сессии (неизменяемый тег,
доверенная сборка, запрет логирования Cookie/Authorization).
