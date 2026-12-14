# Songbook

Android-песенник с локальной библиотекой, текстами и аккордами для гитары и укулеле, транспонированием, прокруткой и MP3. В коде есть поиск по AmDm и 5lad и синхронизация Dropbox. Доступность этих сервисов проверяется отдельно.

**Проверка установки не пройдена.** Play Защита заблокировала сборку 1.1.0-dev (код 5). [Результаты проверки и условия возобновления установки](docs/migration.md#блокировка-установки-на-стенде).

**Осторожно с кнопкой `clear` в настройках.** В текущей реализации она очищает каталог с песнями. Для тестов используйте отдельную сборку Songbook Debug и копии данных.

- [Карта приложения, диаграммы, хранение и риски](docs/architecture.md)
- [Этапы перехода на Kotlin и проверки](docs/migration.md)
- [Библиотеки и совместимость](docs/dependencies.md)
- [Ветки, версии и выпуск APK](docs/releases.md)

## Запуск

Минимальная ОС — Android 12 (API 31). Для текущей сборки нужны JDK 17, Android SDK Platform 32, Build Tools 30.0.3 и Platform Tools. Укажите SDK через `ANDROID_HOME` либо `sdk.dir` в локальном `local.properties`. Gradle Wrapper скачает Gradle 7.3.3. Для первой сборки нужен доступ к репозиториям зависимостей.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
adb devices -l
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n ru.centhis.songbook.debug/ru.centhis.songbook.activities.MainActivity
```

На Xiaomi с запретом установки по ADB откройте APK через системный файловый менеджер. Для подключённого стенда есть локальная команда `songbook-device update`. Она собирает и устанавливает новую тестовую версию через интерфейс телефона. На других машинах этой команды нет.

Обычный пакет `ru.centhis.songbook` и тестовый `ru.centhis.songbook.debug` хранят локальные файлы раздельно. Если войти в один и тот же Dropbox из обеих сборок, облачные файлы могут оказаться общими.
