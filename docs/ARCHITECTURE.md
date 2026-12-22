# Архитектура

Amnezia MT — форк AmneziaWG для Android. Вместо одного процесса `wg-go` на каждый туннель
используется одно ядро **sing-box-lx**, которое держит TUN и любое число WireGuard-эндпоинтов.

## Схема

```
┌──────────────────────────── Android ────────────────────────────┐
│                                                                 │
│  UI (XML / Material 3)                                          │
│    MainActivity · TunnelListFragment · RoutingActivity          │
│                          │                                      │
│                          ▼                                      │
│  Backend (org.amnezia.awg.backend.Backend)                      │
│    SingBoxBackend  ── active tunnels: Map<name, Config>         │
│         │                                                       │
│         ├── RoutingRulesStore ── filesDir/routing.json          │
│         ├── SingBoxConfigBuilder ── JSON sing-box               │
│         └── EngineController ── START / RELOAD / STOP           │
│                          │                                      │
│                          ▼                                      │
│  SingBoxService : VpnService, PlatformInterface                 │
│    ├── TUN 172.19.0.1/30, gvisor, DNS hijack                    │
│    ├── endpoint tunnel_home ── AmneziaWG                         │
│    ├── endpoint tunnel_work ── AmneziaWG                         │
│    └── route rules → endpoint | direct | block                  │
│                                                                 │
└─────────────────────────────────────────────────────────────────┘
```

## Компоненты

| Класс | Ответственность |
|---|---|
| `SingBoxService` | Единственный `VpnService`. Создаёт TUN, поднимает `CommandServer`, реализует `PlatformInterface` (DNS, интерфейсы, владелец соединения), держит foreground-уведомление. |
| `SingBoxBackend` | Реализация `Backend`. Хранит активные туннели, пересобирает конфиг при каждом изменении, уведомляет UI о статусе. |
| `SingBoxConfigBuilder` | Преобразует `Config` + `RoutingSettings` в JSON sing-box: inbounds, endpoints, DNS, route rules. |
| `RoutingRules` | Модель правил (`APP`, `DOMAIN`, `IP`) и JSON-хранилище `routing.json`. |
| `EngineController` | Фасад над сервисом: пишет `engine/config.json` и отправляет action через `startForegroundService`. |
| `Application` | Инициализирует `Libbox.setup(...)`, выбирает `SingBoxBackend`, применяет тему. |
| `RoutingActivity` | UI правил: список, добавление, удаление, выбор маршрута по умолчанию, выбор приложения. |
| `ClashApi` | HTTP-клиент к `experimental.clash_api` на localhost: проверка задержки туннеля и счётчики трафика. |
| `theme.ThemeRepository` / `ThemeInstaller` / `ThemeApplier` | Встроенные и загруженные с GitHub палитры; seed-цвет применяется через `DynamicColors` (Android 12+). |
| `plugin.PluginRepository` / `PluginInstaller` | Загруженные с GitHub наборы правил (`files/plugins/*.json`); `enabled` хранится в файле плагина. При первом открытии экрана `PluginInstaller` сам скачивает официальный `plugins/plugins.json` из репозитория проекта. |
| `PluginsActivity` | UI плагинов: автозагрузка и автообновление официального каталога, установка по `owner/repo` или ссылке, переключатели, чипы тегов и подробности (`PluginDetailsSheet`) с полным описанием, правилами и списком доменов. |
| `tgws.TgWsService` / `TgWsController` | Встроенный модуль **Telegram WS**: foreground-сервис с локальным MTProto-over-WebSocket прокси на `127.0.0.1:1443`, ссылка `tg://proxy`, случайный секрет. Исходящие сокеты прокси защищаются от VPN через `TgSocketProtector` → `VpnService.protect()`. |
| `tgws.proxy.*` | Портированное MIT-ядро tg-ws-proxy (WSS/CF-транспорты, MTProto handshake, пул соединений); см. `NOTICE` и `LICENSE-MIT-TG-WS-PROXY.txt`. |
| `util.AwgProfile` | Разбирает символы 8–9 имени `AWGWarpNN_…` и задаёт подпись и цвет аватарки профиля (1.5 / 2.0 / 3.0 / 3.1). |
| `update.UpdateChecker` / `UpdateInstaller` | Проверяет `releases/latest`, сравнивает тег `v<N>` с `versionCode`, скачивает `ui-release.apk` в `cacheDir` и сверяет подпись с установленным приложением. |
| `UpdateActivity` | Ручная и автоматическая проверка, показ изменений, загрузка и запуск системного установщика через `FileProvider`. |

## Планшетная вёрстка

На устройствах с `smallestScreenWidthDp >= 600` используется `layout-sw600dp`: главный экран
становится двухпанельным (`list_fragment` + `detail_container`), а экраны настроек и
маршрутизации получают колонку с ограничением ширины (`layout_constraintWidth_max`).
`TunnelListFragment` сам выбирает первый туннель, чтобы правая панель не пустовала;
`BaseFragment.clampContentWidth()` дополнительно ограничивает ширину деталей и редактора,
чтобы текстовые поля не растягивались на весь экран планшета.

## Поток запуска

1. UI вызывает `Backend.setState(tunnel, UP, config)`.
2. `SingBoxBackend` добавляет конфиг в `active` и вызывает `applyConfig()`.
3. `SingBoxConfigBuilder.build()` собирает JSON.
4. `EngineController.start()` пишет `filesDir/engine/config.json` и отправляет
   `ACTION_START` в `SingBoxService`.
5. Сервис на отдельном потоке `singbox-engine` создаёт `CommandServer`, TUN и запускает ядро.
6. При изменении набора туннелей или правил приходит `ACTION_RELOAD`; сервис закрывает
   старый `CommandServer` и поднимает новый с тем же TUN.

Остановка последнего туннеля отправляет `ACTION_STOP`: сервис закрывает TUN, снимает
VPN-интерфейс и вызывает `stopSelf()`.

## Генерация конфига

### TUN

```json
{
  "type": "tun",
  "tag": "tun-in",
  "address": ["172.19.0.1/30"],
  "mtu": 1500,
  "auto_route": true,
  "strict_route": false,
  "stack": "gvisor",
  "dns_mode": "hijack"
}
```

Если ни один активный профиль не содержит IPv6-адреса, IPv6 не добавляется в TUN и
эндпоинты, а весь IPv6-трафик отклоняется правилом `ip_version: 6 → reject`. Это убирает
ошибку `missing IPv6 local address` для IPv4-only конфигов.

### Эндпоинты

Каждый активный туннель — объект `type: "wireguard"` в массиве `endpoints`:

- адреса, private key, MTU, listen port;
- peer: address, port, public key, PSK, allowed_ips, keepalive;
- параметры AmneziaWG: `jc/jmin/jmax`, `s1–s4`, `h1–h4`, `i1–i5`;
- тайминги 3.x: `rekey_after_time`, `rekey_timeout`, `reject_after_time`,
  `keepalive_timeout`, `max_handshake_attempts`.

### Маршруты

Порядок правил в `route.rules`:

1. `{"action": "sniff"}` — чтобы доменные правила видели TLS/HTTP/QUIC.
2. `ip_version: 6 → reject`, если IPv6 не поддерживается.
3. Пользовательские правила в порядке добавления.
4. Автоматические правила из `IncludedApplications` / `ExcludedApplications`.

Действие правила — `route` с `outbound` (тег туннеля, `direct`) или `reject` для `block`.

### DNS

```json
{
  "type": "https",
  "tag": "dns-remote",
  "server": "1.1.1.1",
  "detour": "tunnel_home"
}
```

- маршрут по умолчанию — туннель → DoH идёт через него (`detour`);
- маршрут по умолчанию — `direct` → используется UDP-резолвер физической сети
  (`ConnectivityManager`, первый IPv4 DNS), потому что DoH-сокет без `detour` уходит в TUN
  по кругу и все запросы приложений перестают разрешаться;
- если системный резолвер не найден, остаётся DoH без `detour`.

`dns_mode` у TUN — `hijack`: запросы приложений перехватываются и обслуживаются этим
сервером.

## Маршрут по умолчанию

- один туннель и нет правил → final = этот туннель;
- несколько туннелей и нет правил → final = `direct`;
- иначе → выбранное значение, если такой туннель активен, иначе `direct`.

Такое поведение защищает от ситуации «включил два туннеля — пропал интернет», когда первый
сервер недоступен.

## Потоки и синхронизация

- `SingBoxBackend` синхронизирован (`@Synchronized`): UI может менять состояние из корутин.
- `SingBoxService` выполняет запуск/перезапуск ядра в однопоточном
  `Executor("singbox-engine")`, поэтому быстрые переключения не гоняются.
- Статус в UI отправляется через `Handler(Looper.getMainLooper())` с небольшой задержкой и
  повторными попытками, пока сервис не сообщит о запуске, — иначе после перезапуска
  приложения туннели могли навсегда остаться в состоянии «Подключение…».
- Сетевые изменения (Wi-Fi ↔ LTE) приходят через `ConnectivityManager.NetworkCallback`
  в отдельный `HandlerThread`.

## Хранение данных

| Путь | Назначение |
|---|---|
| `filesDir/engine/config.json` | Последний конфиг sing-box. |
| `filesDir/routing.json` | Правила и маршрут по умолчанию. |
| `filesDir/themes/<id>.json` | Загруженные темы оформления. |
| `filesDir/plugins/<id>.json` | Установленные плагины маршрутизации. |
| `cacheDir/updates/*.apk` | Скачанный APK обновления до передачи установщику. |
| `SharedPreferences("updates")` | Время последней проверки и данные доступного релиза для плашки. |
| стандартное хранилище туннелей | `.conf`-файлы и метаданные AmneziaWG. |

Ключи и правила не покидают устройство.

## Обновления

`UpdateChecker` запрашивает `https://api.github.com/repos/Skeltx/Amnezia-MT/releases/latest`
и разбирает тег `v<N>`: номер сборки CI совпадает с `versionCode`, поэтому сравнение
`N > PackageInfo.longVersionCode` однозначно. Баннер на главном экране показывает
закэшированный результат и перепроверяет релизы не чаще раза в сутки; ручная проверка
доступна в **Настройки → О приложении → Обновления**.

`UpdateInstaller` скачивает `ui-release.apk` (при обрыве продолжает с того же байта через
HTTP `Range`, до трёх попыток), проверяет, что подпись архива совпадает
с подписью установленного приложения, и открывает системный установщик через
`FileProvider` (`${applicationId}.updates`). Тихая установка без root невозможна, поэтому
Android всегда показывает подтверждение. Билды `debug` отказываются устанавливать APK.

## Ограничения реализации

- `getStatistics()` и `getLastHandshake()` пока возвращают пустые значения; статус
  «Подключено» — это факт запуска ядра.
- `getConnectionOwnerUid` на части прошивок бросает `SecurityException`; в этом случае
  package-правила не применяются.
- Android не разрешает одновременно `include_package` и `exclude_package`; билдер выбирает
  один из режимов.
- Доменные правила требуют SNI/Host; «голый» IP определяется только IP-правилами.
