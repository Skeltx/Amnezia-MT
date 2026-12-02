# Разработка

## Требования

| Компонент | Версия |
|---|---|
| JDK | 17 |
| Android SDK | 36 (`compileSdk = 36`, `buildTools = 36.0.0`) |
| Минимальная версия | Android 10 (API 29) |
| Gradle | через `./gradlew` |
| NDK | 26.1.10909125 — только если собираете нативные части вручную |

`libbox.aar` (~120 МБ) в git не хранится: его скачивает скрипт с закреплённой версией
`1.14.4-lx.37` и SHA256.

## Первая сборка

```bash
git clone --recurse-submodules https://github.com/Skeltx/Amnezia-MT.git
cd Amnezia-MT

# Linux / macOS
./scripts/fetch-libbox.sh

# Windows (PowerShell)
.\scripts\fetch-libbox.ps1

./gradlew :ui:assembleDebug
```

Готовый APK: `ui/build/outputs/apk/debug/ui-debug.apk`.

Если SDK не находится, создайте `local.properties`:

```properties
sdk.dir=C\:\\Android\\Sdk
```

### Windows

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot'
$env:ANDROID_HOME = 'D:\Android\Sdk'

.\scripts\fetch-libbox.ps1
.\gradlew.bat :ui:assembleDebug
```

## Полезные команды

```bash
./gradlew :ui:assembleDebug          # debug APK
./gradlew :ui:assembleRelease        # release APK (R8, shrinkResources)
./gradlew :ui:testDebugUnitTest      # unit-тесты
./gradlew :ui:lintDebug              # Android Lint
./gradlew :tunnel:test               # тесты парсера конфигов
```

Проверка сгенерированного конфига sing-box:

```bash
sing-box check -c ui/build/sample-singbox.json
```

Unit-тест `SingBoxConfigBuilderTest` складывает пример конфига в `ui/build/sample-singbox.json`.

## Запуск на эмуляторе

```bash
# создать AVD (один раз)
avdmanager create avd -n awg_test -k "system-images;android-35;google_apis;x86_64"

# запустить
emulator -avd awg_test -no-window -no-audio -no-boot-anim \
         -gpu swiftshader_indirect -no-snapshot -accel on

# установить
adb install -r -t ui/build/outputs/apk/debug/ui-debug.apk
```

Для отладки удобно держать тестовые конфиги прямо в каталоге приложения:

```bash
adb root
adb push home.conf /data/data/org.amnezia.awg.debug/files/home.conf
adb push work.conf /data/data/org.amnezia.awg.debug/files/work.conf
adb shell am force-stop org.amnezia.awg.debug
```

Правила маршрутизации лежат в `files/routing.json`:

```json
{
  "defaultOutbound": "direct",
  "rules": []
}
```

Сгенерированный конфиг ядра:

```bash
adb shell run-as org.amnezia.awg.debug cat files/engine/config.json
```

Логи ядра и сервиса:

```bash
adb logcat -s AmneziaWG/SingBox AmneziaWG/Engine
```

## Структура проекта

```
ui/
  src/main/java/org/amnezia/awg/
    activity/        экраны (Main, Routing, Settings, LogViewer)
    fragment/        список туннелей, детали, импорт
    engine/          sing-box: сервис, backend, билдер, правила
    backend/         интерфейс Backend и модель Tunnel
    config/          парсер .conf
  src/main/res/      XML-разметка, темы, строки, иконки
  src/test/          unit-тесты
tunnel/              Java-парсер AmneziaWG (без JNI-сборки)
docs/                документация и скриншоты
scripts/             загрузка libbox
ci/                  ключ для подписи sideload-релизов
```

## Релизы и CI

`.github/workflows/ci.yml` на каждый push в `master`:

1. скачивает `libbox.aar`;
2. собирает `assembleDebug` и `assembleRelease` с `-PamneziawgVersionCode=<номер запуска>`;
3. подписывает release APK ключом `ci/amnezia-mt-debug.jks`;
4. публикует GitHub Release `v<номер запуска>` с двумя APK.

Ключ `ci/amnezia-mt-debug.jks` публичный и нужен только для того, чтобы обновления
устанавливались поверх друг друга. **Не используйте его для Google Play** — для магазина
настройте отдельный keystore через secrets.

`versionCode` релиза всегда равен номеру тега, поэтому приложение само видит новые
сборки. Локальная `assembleRelease` использует `amneziawgVersionCode` из
`gradle.properties` и остаётся неподписанной: для проверки автообновления подпишите её
`apksigner` тем же ключом или тестируйте на APK из релиза.

## Частые проблемы

| Симптом | Причина / решение |
|---|---|
| `libbox.aar` не найден | Запустите `scripts/fetch-libbox.*`. |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | Установленная версия подписана другим ключом. Удалите её один раз. |
| `missing IPv6 local address` | Профиль IPv4-only; билдер уже отключает IPv6, проверьте, что используется актуальная сборка. |
| Правило по приложению не работает | `getConnectionOwnerUid` вернул `INVALID_UID` (ограничение прошивки). |
| Нет интернета при двух туннелях | Маршрут по умолчанию должен быть `Напрямую` или рабочий туннель. |
| `Подключено`, но трафика нет | Ядро запущено, handshake не прошёл: проверьте сервер и ключи. |

## Стиль кода

- Kotlin, 4 пробела, без wildcard-импортов.
- Новые строки интерфейса — в `values/strings.xml` и `values-ru/strings.xml`.
- Логика маршрутизации — только в `engine/`, UI не должен знать про sing-box JSON.
- Для изменений в генерации конфига добавляйте тест в `SingBoxConfigBuilderTest`.
