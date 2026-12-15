# Songbook

Android-песенник с локальной библиотекой, текстами и аккордами для гитары и укулеле, транспонированием, прокруткой и MP3. Есть поиск по AmDm и 5lad и синхронизация с Dropbox. Доступность внешних сервисов проверяется отдельно.

**Кнопка `clear` в настройках удаляет все локальные песни и схемы аккордов.** Для тестов используйте отдельную сборку Songbook Debug и копии данных.

## Сборка

Минимальная ОС — Android 12 (API 31). Нужны JDK 17, Android SDK Platform 37.0, Build Tools 36.0.0 и Platform Tools для устройства. Укажите SDK через `ANDROID_HOME` либо `sdk.dir` в локальном `local.properties`. Gradle Wrapper загружает Gradle 9.6.0. Первая сборка требует доступа к репозиториям зависимостей.

```sh
./gradlew :music:test :app:testDebugUnitTest :app:assembleDebug
./gradlew :app:lintDebug :app:assembleDebugAndroidTest :app:assembleRelease
```

Тестовый APK создаётся в `app/build/outputs/apk/debug/app-debug.apk`. Пакет `ru.centhis.songbook.debug` использует отдельные данные и ключ подписи. Установка через ADB зависит от настроек телефона. Перед установкой проверьте [состояние стенда](docs/migration.md).

- [Архитектура и хранение данных](docs/architecture.md)
- [Перенос на Kotlin и проверка совместимости](docs/migration.md)
- [Библиотеки и инструменты](docs/dependencies.md)
- [Ветки, версии и выпуск APK](docs/releases.md)
