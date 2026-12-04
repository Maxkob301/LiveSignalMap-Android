# LiveSignalMap Android

Android-клиент LiveSignalMap сохраняет измерения в Room и отправляет подходящие записи через фоновую очередь WorkManager. Тепловая карта загружает агрегаты сервера через отдельные GET-запросы.

## Очередь и API v2

- Клиент отправляет Wi-Fi через `POST /api/v2/measurements/wifi`, а Mobile через `POST /api/v2/measurements/mobile`.
- Запрос содержит UUID записи Room в `clientMeasurementId`, время начала в UTC в `measuredAt`, скорости и nullable `latencyMs`. Для Wi-Fi передаются BSSID и nullable RSSI. Для Mobile передаются оператор и ID аудитории. Координаты и идентификаторы SIM остаются вне запроса.
- Повтор отправляется с исходным UUID и данными измерения. Сервер возвращает `201` при первой записи и `200` при эквивалентном повторе. Другие данные под тем же UUID дают `409`.
- В автоматическую очередь попадают только `PENDING` с `capturedByApp = true` и `campusLocationStatus = INSIDE`. WorkManager требует подключения к сети. Приложение восстанавливает обработку очереди при старте и периодически проверяет оставшиеся записи.
- Сетевой сбой, некорректное подтверждение и HTTP `408`, `429`, `502–504` допускают до пяти автоматических попыток за цикл. Обычные задержки составляют 30, 60, 120 и 240 секунд. Корректный числовой `Retry-After` или HTTP-date может отложить повтор. При отсутствующем, отрицательном, некорректном или прошедшем значении действует обычная задержка. Момент повтора для числа за пределами диапазона миллисекунд ограничен `Long.MAX_VALUE`, поэтому автоматический повтор для такой записи практически отложен бессрочно.
- Отмена до передачи запроса сетевому клиенту освобождает резерв. После передачи попытка засчитывается. Если ответ уже получен, клиент сохраняет известный результат перед распространением отмены. Если последняя попытка прервана с неизвестным результатом, запись становится `FAILED` с возможностью ручного повтора исходного UUID.
- При гибели процесса после записи резерва сохраняются номер попытки и срок возобновления. Восстановление ждёт этот срок. Исчерпанный резерв переводится в `FAILED` без дополнительной автоматической отправки.

| Статус | Значение |
|---|---|
| `LOCAL_ONLY` | Измерение хранится на устройстве |
| `PENDING` | Запись ожидает автоматической отправки |
| `SYNCED` | Сервер подтвердил отправку. Wi-Fi с результатом `UNMAPPED` сохраняется на сервере и остаётся вне тепловой карты |
| `FAILED` | Автоматическая отправка завершена. Для повторяемых ошибок история предлагает явный ручной повтор |

Схема Room v4 хранит результат привязки, причину сбоя, число попыток и дату следующей отправки. Миграция 3 → 4 сохраняет существующие записи и их статусы.

## Оформление Compose

В `app/src/main/java/com/livesignalmap/mobile/ui/theme/` находятся светлая и тёмная палитры (`Color.kt`), типографика (`Type.kt`), отступы и скругления (`Dimensions.kt`). `LiveSignalMapTheme` подбирает палитру по системной теме. Для изменений всего приложения меняйте эти значения. Для изменений отдельных карточек, заголовков и уведомлений начните с `ui/components/SignalComponents.kt`, для карточек измерений и панели аудитории — с соответствующих Compose-файлов в `ui/screens/`.

Семантические цвета тепловой карты и статусов синхронизации также находятся в `Color.kt`. Превью общих компонентов и метрик можно открыть в Android Studio без backend.

## Сборка и проверки

Стандартный Debug использует `http://10.0.2.2:8081/`. Для Release требуется HTTPS-адрес, заданный свойством Gradle `livesignalmap.releaseBaseUrl`. Свойство `livesignalmap.debugBaseUrl` задаёт адрес E2E-сборки с отдельным пакетом `com.livesignalmap.mobile.e2e`.

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --console=plain
```

### Локальные инструментальные тесты

Профиль `livesignalmap.isolatedLocalTests=true` собирает пакет `com.livesignalmap.mobile.localtests` с отдельными Room и WorkManager и сетевым адресом в домене `.invalid`. Скрипт запускает 18 явно перечисленных локальных тестов. Сквозные тесты, записывающие измерения в тестовый backend, запускаются отдельно. Для локальных тестов координаты эмулятора не требуются.

Из корня проекта в Windows PowerShell 5.1 или новее, с запущенным тестовым эмулятором и `adb` в PATH:

```powershell
.\gradlew.bat '-Plivesignalmap.isolatedLocalTests=true' :app:assembleDebug :app:assembleDebugAndroidTest --console=plain
if ($LASTEXITCODE -ne 0) { throw 'Не удалось собрать localtests APK' }

$adb = (Get-Command adb.exe -ErrorAction Stop).Source
& $adb -e install -r '.\app\build\outputs\apk\debug\app-debug.apk'
if ($LASTEXITCODE -ne 0) { throw 'Не удалось установить localtests APK' }

& $adb -e install -r -t '.\app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk'
if ($LASTEXITCODE -ne 0) { throw 'Не удалось установить инструментальный APK' }

.\scripts\Run-LocalInstrumentation.ps1 -Adb $adb
```

При нескольких устройствах используйте `adb -s <serial>` для установки и передайте тот же serial через `-DeviceSerial`. Ожидаемый итог — `Local instrumentation succeeded: 18 tests in 7 groups.`
