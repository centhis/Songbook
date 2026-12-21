# Google Диск для релизного APK Songbook

Инструкция для владельца проекта Google Cloud. Пользователю уже настроенной сборки достаточно выбрать аккаунт в настройках Songbook и запустить синхронизацию вручную. Публикация APK на GitHub и открытие доступа к Google Диску для внешних пользователей выполняются отдельно.

## 1. Сверить подпись

Для APK из [GitHub Releases](https://github.com/centhis/Songbook/releases/latest) создайте клиент со следующими данными.

| Поле | Значение |
| --- | --- |
| Тип приложения | Android |
| Имя клиента в консоли | Songbook Release |
| Package name | `ru.centhis.songbook` |
| SHA-1 certificate fingerprint | `63:88:4A:D7:58:1A:5F:A7:8E:94:CD:6D:22:B6:25:17:0C:DB:A8:6E` |
| API | Google Drive API |
| OAuth scope | `https://www.googleapis.com/auth/drive` |

Чтобы сверить значения, скачайте подписанный `songbook-release.apk` и выполните в папке с файлом команды Android SDK Build Tools.

```sh
tools="$ANDROID_HOME/build-tools/36.0.0"
"$tools/aapt" dump badging songbook-release.apk | head -1
"$tools/apksigner" verify --print-certs songbook-release.apk | grep 'certificate SHA-1 digest'
```

Сравнивайте строку **certificate SHA-1 digest** без учёта регистра и двоеточий. Контрольная сумма из `SHA256SUMS` относится к файлу и меняется с каждым выпуском. При сохранении пакета и ключа подписи регистрация Android-клиента делается один раз. [Как Google идентифицирует Android-приложение](https://developers.google.com/android/guides/client-auth).

## 2. Настроить проект

1. В [Google Cloud Console](https://console.cloud.google.com/projectselector2/home/dashboard) выберите проект для релиза. Если уже настроили тестовый вход, проверьте, какой проект выбран в верхней панели. Все дальнейшие шаги выполняйте в одном проекте. Для публичного выпуска Google рекомендует [отделить рабочий проект от тестового](https://developers.google.com/identity/protocols/oauth2/production-readiness/policy-compliance). Изменение аудитории затронет все клиенты выбранного проекта.
2. Откройте [Google Drive API](https://console.cloud.google.com/apis/library/drive.googleapis.com). Нажмите **Enable**. Если уже доступна кнопка **Manage**, API включён.
3. Откройте [Google Auth Platform](https://console.cloud.google.com/auth/overview). Для нового проекта нажмите **Get started**. В [Branding](https://console.cloud.google.com/auth/branding) укажите название Songbook, адрес поддержки и контакт разработчика. Сохраните данные.
4. В [Audience](https://console.cloud.google.com/auth/audience) для обычных аккаунтов Gmail выберите **External**. На этапе **Testing** в разделе **Test users → Add users** добавьте почту аккаунта, который будете выбирать на телефоне. Если проект уже работает в **Production**, не переводите его обратно в тестовый режим ради этой проверки. [Настройка аудитории и экрана согласия](https://developers.google.com/workspace/guides/configure-oauth-consent).
5. В [Data Access](https://console.cloud.google.com/auth/scopes) откройте **Add or remove scopes**, найдите точный адрес из таблицы и нажмите **Update → Save**. В разделе **Restricted scopes** должна появиться строка Google Drive API со значением `…/auth/drive`. Если она уже есть, повторно добавлять её не нужно.
6. В [Clients](https://console.cloud.google.com/auth/clients) проверьте существующие Android-клиенты. Если пары из таблицы нет, выберите **Create client → Android**. Скопируйте имя пакета и SHA-1 из таблицы, нажмите **Create**. Сохраните существующий клиент `ru.centhis.songbook.debug` для тестового телефона. [Создание Android-клиента](https://developers.google.com/workspace/guides/create-credentials#android).

[Код авторизации](../app/src/main/kotlin/ru/centhis/songbook/drive/DriveAuthorization.kt) запрашивает доступ через Google Play Services на устройстве. Вставлять Client ID в код, загружать JSON в репозиторий, заводить сервисный аккаунт или передавать кому-либо ключ подписи и пароль не требуется. Кнопка **Verify app ownership** относится к приложениям в Google Play. Для APK с GitHub этот шаг можно пропустить. [Авторизация на Android](https://developer.android.com/identity/authorization#verify-app-ownership).

## 3. Проверить вход на телефоне

1. Установите подписанный APK на телефон с Google Play Services. В **⋮ → О приложении** проверьте версию без суффикса `-dev` или `-diagnostic`.
2. В настройках Songbook выберите отдельную тестовую папку. В разделе **Google Диск** нажмите **Выбрать аккаунт** или **Сменить аккаунт**. Выберите добавленный адрес и подтвердите доступ. Проверьте адрес в настройках. Сам выбор аккаунта не запускает обмен.
3. Перезапустите приложение. Адрес должен сохраниться. Выполните [проверку обмена файлами](release-checklist.md#облачные-сервисы) с тестовой папкой и тестовым аккаунтом. Разрешение Google распространяется на весь Диск. Songbook ограничивает обмен папкой **Мой диск → Songbook → songs**.
4. В режиме **Testing** доступ к этому разрешению у тестового пользователя истекает через семь дней после согласия. Повторный запрос разрешения в таком случае ожидаем. [Ограничения Testing и Production](https://support.google.com/cloud/answer/15549945?hl=en).

## 4. Открыть доступ для внешних пользователей

Вход тестировщика подтверждает настройку клиента, но ещё не подтверждает доступ для остальных пользователей. Для публичного приложения проверьте следующие пункты.

- [ ] Заполните **Branding**. Укажите доступную без входа страницу приложения, ссылку на политику конфиденциальности и адрес поддержки. Подтвердите владение используемым доменом через Search Console. [Требования к бренду](https://developers.google.com/identity/protocols/oauth2/production-readiness/brand-verification).
- [ ] В **Data Access** обоснуйте полный доступ. Songbook должен читать и изменять файлы в дереве Songbook, в том числе загруженные с компьютера без выбора каждого файла в приложении. Разрешение `drive.file` не даёт автоматического доступа ко всем таким файлам. Опишите, как выбирается версия, когда удаляются файлы и как пользователь запускает обмен. [Ограничения Google Drive](https://developers.google.com/workspace/drive/api/guides/api-specific-auth).
- [ ] Подготовьте видео со входом, экраном согласия и ручной синхронизацией двух тестовых песен в обе стороны. Не показывайте личные данные и токены. Опишите, что приложение работает с API с телефона. Учтите возможность отдельного ручного обмена теми же локальными файлами через Dropbox.
- [ ] В **Audience** для готового публичного проекта выберите **Publish app** и проверьте статус **In production**. В **Verification Center** отправьте материалы на проверку бренда и разрешения. Проверьте решение Google по полному доступу. Само переключение в Production не снимает предупреждение о непроверенном приложении или ограничения доступа. Google может запросить дополнительные сведения или оценку безопасности при передаче данных через серверы. [Проверка restricted scopes](https://developers.google.com/identity/protocols/oauth2/production-readiness/restricted-scope-verification).
- [ ] Выполните проверку из раздела 3 с отдельным аккаунтом, который не состоит в **Test users** и не администрирует проект. Зафиксируйте фактические статусы, доступ и результат обмена.

## Если вход не завершился

| Симптом | Что сверить |
| --- | --- |
| Google не распознал сборку, `UNREGISTERED_ON_API_CONSOLE` | Android-клиент, точный пакет без `.debug` и SHA-1 сертификата установленного APK. |
| Тестировщик входит, другой пользователь получает отказ | Аудиторию, список тестировщиков, статус проверки разрешения и ограничения администратора Google Workspace. |
| После входа не хватает прав или API отвечает отказом | Включён ли Drive API в проекте клиента, сохранён ли полный scope в Data Access и подтвердил ли его пользователь. |
| Вход прошёл, файл не появился | Адрес аккаунта, ручной запуск обмена, единственную папку Songbook в корне «Моего диска» и путь `songs/Исполнитель/Песня/text.txt`. |
