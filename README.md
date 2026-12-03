<div align="center">

<img src="docs/logo.png" width="132" alt="Amnezia MT" />

# Amnezia MT

**Android-клиент AmneziaWG с несколькими туннелями одновременно  
и маршрутизацией по приложениям, доменам и IP-адресам.**

[![Последний релиз](https://img.shields.io/github/v/release/Skeltx/Amnezia-MT?style=flat-square&label=release&color=2ea043)](https://github.com/Skeltx/Amnezia-MT/releases/latest)
[![CI](https://img.shields.io/github/actions/workflow/status/Skeltx/Amnezia-MT/ci.yml?branch=master&style=flat-square&label=CI)](https://github.com/Skeltx/Amnezia-MT/actions/workflows/ci.yml)
[![Лицензия: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-8957e5?style=flat-square)](LICENSE)
[![Android 10+](https://img.shields.io/badge/Android-10%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](#требования)
[![AmneziaWG 1.x–3.x](https://img.shields.io/badge/AmneziaWG-1.x%E2%80%933.x-1f6feb?style=flat-square)](https://amnezia.org)

[Скачать APK](https://github.com/Skeltx/Amnezia-MT/releases/latest) ·
[Маршрутизация](docs/ROUTING.md) ·
[Плагины](docs/PLUGINS.md) ·
[Темы](docs/THEMES.md) ·
[Архитектура](docs/ARCHITECTURE.md) ·
[Сборка](docs/DEVELOPMENT.md) ·
[Релизы](docs/RELEASES.md) ·
[English](README.en.md)

</div>

---

**Amnezia MT** — форк [AmneziaWG для Android](https://github.com/amnezia-vpn/amneziawg-android) с
собственным ядром маршрутизации на [sing-box-lx](https://github.com/Leadaxe/sing-box-lx).
Вместо одного активного туннеля приложение поднимает **один TUN и сколько угодно
AmneziaWG/WireGuard-эндпоинтов**, а правила решают, куда направить трафик каждого
приложения, домена или подсети.

## Возможности

| | |
|---|---|
| 🧩 **Несколько туннелей сразу** | Один Android `VpnService`, один TUN, N активных AmneziaWG-подключений. |
| 📱 **Маршрутизация по приложению** | `com.android.chrome` → один туннель, банк → другой, остальное → напрямую. |
| 🌐 **Маршрутизация по домену** | `example.org` и поддомены определяются через TLS/HTTP/QUIC-sniffing. |
| 🔢 **Маршрутизация по IP/CIDR** | Отдельные подсети можно отправить в туннель, напрямую или заблокировать. |
| 🎛 **Маршрут по умолчанию** | `Напрямую`, `Блокировать` или любой из активных туннелей. |
| 🔐 **AmneziaWG 1.x–3.x** | `Jc/Jmin/Jmax`, `S1–S4`, `H1–H4`, `I1–I5`, padding и тайминги 3.x передаются в ядро как есть. |
| 🏷 **Версия конфига на аватарке** | Файлы `AWGWarpNN_….conf` с awgconfig.com показывают версию (1.5, 2.0, 3.0, 3.1) и цвет бейджа прямо в списке туннелей. |
| 🎨 **Темы и оформление** | 8 палитр, динамические цвета Material You на Android 12+, загрузка своих тем с GitHub, светлый / тёмный / системный режим и выбор языка. |
| 🧩 **Плагины маршрутизации** | Наборы правил с GitHub: «Russian Domens» пускает банки и российские сайты мимо VPN. Ничего не входит в APK по умолчанию. |
| ⬆️ **Автообновление** | Проверка GitHub Releases и плашка на главном экране: нажатие скачивает APK, проверяет подпись и открывает системный установщик. |
| 🚫 **Без root и без аналитики** | Обычный `VpnService`, все ключи и правила хранятся только на устройстве. |
| 🖥 **Планшеты** | Две панели (список и детали) в портретной и альбомной ориентации, ширина форм ограничена для читаемости. |

## Скриншоты

| Главный экран (светлая) | Главный экран (тёмная) | Маршрутизация |
|:---:|:---:|:---:|
| <img src="docs/screens/main-light.png" width="300" alt="Светлая тема" /> | <img src="docs/screens/main-dark.png" width="300" alt="Тёмная тема" /> | <img src="docs/screens/routing.png" width="300" alt="Маршрутизация" /> |

| Детали туннеля | Добавление туннеля | Планшет |
|:---:|:---:|:---:|
| <img src="docs/screens/tunnel-detail.png" width="300" alt="Детали туннеля" /> | <img src="docs/screens/add-tunnel.png" width="300" alt="Добавление туннеля" /> | <img src="docs/screens/tablet.png" width="300" alt="Планшет" /> |

| Темы | Плагины | Обновление |
|:---:|:---:|:---:|
| <img src="docs/screens/themes.png" width="300" alt="Выбор темы" /> | <img src="docs/screens/plugins.png" width="300" alt="Плагины маршрутизации" /> | <img src="docs/screens/update-banner.png" width="300" alt="Плашка обновления" /> |

## Установка

1. Скачайте `ui-release.apk` со [страницы релизов](https://github.com/Skeltx/Amnezia-MT/releases/latest).
2. Разрешите установку из неизвестных источников и откройте APK.
3. При первом запуске разрешите приложению создать VPN-подключение.

> **Важно.** Релизы начиная с **v34** подписаны постоянным ключом
> `ci/amnezia-mt-debug.jks`. Если у вас стоит v31–v33, удалите старую версию один раз —
> дальше обновления будут устанавливаться поверх.

Начиная с **v47** приложение само проверяет новые релизы: на главном экране появляется плашка
«Вышло обновление Amnezia MT». Нажатие скачивает APK, сверяет подпись с установленной версией
и открывает системный установщик. Разрешение «Установка неизвестных приложений» нужно выдать
один раз; Android всё равно попросит подтвердить установку — тихая установка без root невозможна.
Если соединение оборвётся, загрузка продолжится с того же места при повторном нажатии.

### Требования

- Android **10 (API 29)** или новее;
- архитектура `arm64-v8a`, `armeabi-v7a` или `x86_64`;
- root **не нужен**.

## Быстрый старт

1. **Добавьте конфиг.** Нажмите «＋» и импортируйте `.conf` из AmneziaWG (файл или QR-код).
2. **Включите туннель.** Переключатель на карточке туннеля. Можно включить сразу несколько.
3. **Настройте маршруты.** Кнопка **Маршрутизация** → добавьте правила или выберите маршрут по умолчанию.
4. **Проверьте главный экран.** Строка `Маршрут по умолчанию: …` показывает, куда идёт трафик.

## Как работает маршрутизация

Правило состоит из **типа цели**, **самой цели** и **действия**:

| Тип цели | Пример | Что совпадает |
|---|---|---|
| Приложение | `com.android.chrome` | Весь трафик пакета (по UID). |
| Домен | `example.org`, `*.example.org` | Домен и его поддомены после sniffing. |
| IP / CIDR | `10.0.0.0/8`, `1.1.1.1` | Адрес назначения. |

Действие — это имя туннеля, **Напрямую** (`direct`) или **Блокировать** (`block`).

### Маршрут по умолчанию

- **Один активный туннель и нет правил** → весь трафик идёт через него, как в обычном VPN.
- **Два и более активных туннеля и нет правил** → маршрут по умолчанию `Напрямую`, чтобы
  недоступный сервер не «отключал интернет». Нужный туннель выбирается вручную.
- **Есть правила** → они имеют приоритет над маршрутом по умолчанию.

Подробнее: [docs/ROUTING.md](docs/ROUTING.md).

## Версия конфига на аватарке

awgconfig.com называет файлы `AWGWarpNN_xxxx.conf`, где символы **8–9** задают профиль
AmneziaWG. Amnezia MT читает их из имени туннеля и заменяет букву **M** на цветной бейдж:

| Символы | Профиль | Цвет |
|:---:|:---|:---|
| `15` | Legacy 1.5 | Серый `#64748B` |
| `20` | AmneziaWG 2.0 | Зелёный `#22C55E` |
| `30` | AmneziaWG 3.0 | Фиолетовый `#A78BFA` |
| `31` | AmneziaWG 3.1 | Синий `#3B82F6` |

Например, `AWGWarp31_k3f9.conf` станет туннелем `AWGWarp31_k3f9` с бейджем **3.1**, а в
деталях появится подпись `AmneziaWG 3.1`. Цвета взяты с awgconfig.com. Если имя не
начинается с `AWGWarp` или профиль неизвестен, остаётся обычная иконка **M**.

## Темы

**Настройки → Внешний вид → Цветовая схема.** Восемь встроенных палитр, «Динамическая»
на Android 12+ берёт цвет обоев. Кнопка **Добавить с GitHub** принимает ссылку на
`themes.json` или репозиторий `owner/repo`; долгое нажатие на загруженную тему удаляет её.

```json
{ "themes": [ { "id": "sunset", "name": "Sunset", "author": "you", "seed": "#FF7043" } ] }
```

Официальный набор тем лежит в [themes/themes.json](themes/themes.json). Чтобы установить его,
вставьте ссылку
`https://raw.githubusercontent.com/Skeltx/Amnezia-MT/HEAD/themes/themes.json`.

Подробнее: [docs/THEMES.md](docs/THEMES.md).

## Плагины

**Настройки → Маршрутизация → Плагины.** Плагин — это JSON-набор правил, который приложение
скачивает с GitHub; в APK не входит ни один плагин. При первом открытии экрана приложение
само загружает официальный каталог `plugins/plugins.json` из этого репозитория, поэтому
известные плагины уже видны и включены. Кнопка **Добавить с GitHub** принимает `owner/repo`
или ссылку на `plugins.json`, переключатель включает и выключает правила, а нажатие на
карточку открывает подробности: полное описание, теги, статистику и все правила. У плагинов
с тегом **Домен** там же показывается отдельный список доменов с кнопкой «Скопировать»;
устаревшие официальные паки обновляются автоматически.

Официальный каталог — [plugins/plugins.json](plugins/plugins.json) в этом репозитории.
Плагин **Russian Domens**: `.ru`, `.su`, `.рф`, банки, госуслуги, операторов и маркетплейсы
он пускает напрямую, мимо VPN. Ваши собственные правила с экрана «Маршрутизация» имеют
приоритет над плагином.

<img src="docs/screens/plugin-details.png" width="320" alt="Подробности плагина" />

```json
{
  "plugins": [
    { "id": "russian-domens", "name": "Russian Domens", "version": 2,
      "tags": ["Домен", "Приложения", "Россия", "Банки"],
      "rules": [ { "type": "domain", "value": "*.ru", "action": "direct" } ] }
  ]
}
```

Подробнее: [docs/PLUGINS.md](docs/PLUGINS.md).

## Сборка

```bash
git clone --recurse-submodules https://github.com/Skeltx/Amnezia-MT.git
cd Amnezia-MT

# Скачать закреплённый libbox.aar (≈120 МБ, в git не хранится)
./scripts/fetch-libbox.sh          # Windows: .\scripts\fetch-libbox.ps1

./gradlew :ui:assembleDebug        # debug APK
./gradlew :ui:assembleRelease      # release APK с R8
```

Нужны **JDK 17** и **Android SDK 36**. Полная инструкция, тесты и запуск на эмуляторе —
в [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

## Архитектура

```
VpnService (SingBoxService)
└── sing-box-lx
    ├── TUN 172.19.0.1/30 (gvisor, DNS hijack)
    ├── endpoint tunnel_home  ── AmneziaWG 1.x/2.0/3.x
    ├── endpoint tunnel_work  ── AmneziaWG 1.x/2.0/3.x
    └── route: package / domain / ip_cidr → endpoint | direct | block
```

- `SingBoxConfigBuilder` собирает JSON sing-box из конфигов и правил;
- `SingBoxBackend` реализует `Backend` и держит набор активных туннелей;
- `EngineController` запускает, перезагружает и останавливает сервис;
- правила хранятся в `filesDir/routing.json`, сгенерированный конфиг — в `filesDir/engine/config.json`.

Подробнее: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Статус

Проверено на эмуляторе Android 15 (API 35, x86_64):

- два AmneziaWG-эндпоинта работают одновременно;
- Chrome и GMS маршрутизируются в разные туннели;
- доменное правило срабатывает после TLS/HTTP sniffing;
- остановка последнего туннеля корректно убирает VPN-интерфейс;
- release-сборка после R8 запускается и поднимает VPN.

**Ограничения текущей версии:**

- реальный handshake проверяйте на своём AmneziaWG-сервере — тестовых ключей в репозитории нет;
- статус «Подключено» означает, что ядро запущено, а не что handshake прошёл;
- статистика и время последнего handshake пока не отображаются;
- DNS — DoH `1.1.1.1` (при выбранном туннеле запросы идут через него);
- APK пока universal, без ABI-splits.

## Приватность

Приложение не содержит аналитики и рекламы, не отправляет конфиги и ключи на сторонние
серверы. Всё, что нужно для работы, лежит в приватном каталоге приложения.

## Лицензии

Форк распространяется под **GPL-3.0**, потому что включает sing-box-lx.
Исходники AmneziaWG остаются под **Apache-2.0** — см. [`LICENSE-APACHE-2.0`](LICENSE-APACHE-2.0).
Сторонние компоненты перечислены в [`NOTICE`](NOTICE).

<div align="center">
<sub>Сделано на основе AmneziaWG и sing-box-lx. AmneziaWG — торговая марка Amnezia.</sub>
</div>
