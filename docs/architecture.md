# Архитектура Songbook

Карта исходной Java-версии на коммите `6e366ac`. Выводы основаны на чтении кода. Работа внешних сайтов и Dropbox требует отдельной проверки.

## Как устроено приложение сейчас

Songbook — один Android-модуль `app` с экранными классами на Java, XML-разметкой и списками на RecyclerView. Активности отвечают за навигацию, состояние и файловые операции. Состояние передаётся через `Intent`, в том числе сериализуемыми моделями `Item` и `SearchSongResult`. Репозитории и ViewModel в исходниках отсутствуют. [Модуль](../app/build.gradle#L1) · [Манифест](../app/src/main/AndroidManifest.xml#L22) · [Модель Item](../app/src/main/java/ru/centhis/songbook/data/Item.java#L5) · [Модель результата поиска](../app/src/main/java/ru/centhis/songbook/data/SearchSongResult.java#L6)

```mermaid
flowchart LR
    launcher["MainActivity<br/>Исполнители"] --> catalog["ListSongActivity<br/>Песни исполнителя"]
    catalog --> reader["TextSongActivity<br/>Текст, аккорды и MP3"]
    catalog --> editor["EditTextActivity<br/>Редактор"]
    reader --> editor
    reader --> songPrefs["SettingsSongActivity<br/>Настройки песни"]
    editor --> reader
    songPrefs --> reader
    launcher --> search["SearchActivity<br/>AmDm и 5lad"]
    catalog --> search
    search --> preview["AddSongActivity<br/>Просмотр и сохранение"]
    preview --> reader
    launcher --> settings["SettingsActivity<br/>Настройки приложения"]
    catalog --> settings
    settings --> sync["DbxUtil / Dropbox SDK"]
    search --> sites["Внешние сайты<br/>Jsoup и WebView"]
    preview --> sites
    reader --> media["Файлы приложения"]
    editor --> media
    preview --> media
    sync <--> media
```

| Участок | Ответственность |
| --- | --- |
| Каталог | `MainActivity` читает исполнителей, `ListSongActivity` читает папки песен. Оба экрана фильтруют список в памяти. Источник выбранного элемента передаётся как путь. [Исполнители](../app/src/main/java/ru/centhis/songbook/activities/MainActivity.java#L137) · [Песни](../app/src/main/java/ru/centhis/songbook/activities/ListSongActivity.java#L140) |
| Просмотр песни | `TextSongActivity` читает текст и настройки, рендерит аккорды, запускает MP3 и автопрокрутку. `Song` загружает файл, распознаёт аккорды, переносит строки, транспонирует ноты. [Экран](../app/src/main/java/ru/centhis/songbook/activities/TextSongActivity.java#L115) · [Парсер](../app/src/main/java/ru/centhis/songbook/data/Song.java#L26) |
| Редактирование | `EditTextActivity` читает и сохраняет текст гитарной или укулельной версии. При отсутствии укулельного текста может использовать гитарный как исходник. [Редактор](../app/src/main/java/ru/centhis/songbook/activities/EditTextActivity.java#L40) |
| Поиск и добавление | `SearchActivity` показывает результаты AmDm или каталог 5lad. `AddSongActivity` загружает HTML песни, показывает предпросмотр и сохраняет текст в локальную коллекцию. [Поиск](../app/src/main/java/ru/centhis/songbook/activities/SearchActivity.java#L108) · [Загрузка](../app/src/main/java/ru/centhis/songbook/activities/AddSongActivity.java#L70) · [Сохранение](../app/src/main/java/ru/centhis/songbook/activities/AddSongActivity.java#L232) |
| Настройки и синхронизация | `SettingsActivity` наследует `DropboxActivity`, хранит глобальные параметры и запускает синхронизацию. `SettingsSongActivity` ведёт параметры отдельной песни. [Настройки приложения](../app/src/main/java/ru/centhis/songbook/activities/SettingsActivity.java#L35) · [Настройки песни](../app/src/main/java/ru/centhis/songbook/activities/SettingsSongActivity.java#L45) |

## Данные и интеграции

| Хранилище | Контракт, который нужно сохранить при миграции |
| --- | --- |
| Песни и аудио | Приватный каталог `filesDir/songs/<исполнитель>/<название>/`. В песне используются `text.txt`, `ukulele.txt` и необязательный `song.mp3`. Индекс строится обходом дерева. [Каталоги](../app/src/main/java/ru/centhis/songbook/activities/MainActivity.java#L81) · [Формат и имена](../app/src/main/java/ru/centhis/songbook/data/SettingsContract.java#L22) · [Аудио](../app/src/main/java/ru/centhis/songbook/activities/TextSongActivity.java#L59) |
| Настройки песни | `songPrefs.json` рядом с текстом. Существующий формат хранит числа строками, логические значения строками `t` и `f`. [Открытие](../app/src/main/java/ru/centhis/songbook/activities/TextSongActivity.java#L120) · [Формат](../app/src/main/java/ru/centhis/songbook/util/MBJsonSharedPrefs.java#L39) |
| Общие настройки | Именованный `SharedPreferences` хранит параметры отображения и прокрутки, текущего исполнителя и путь, очередь удаления для Dropbox. Удаление песни записывает относительный путь в строку с разделителем. [Ключи](../app/src/main/java/ru/centhis/songbook/data/SettingsContract.java#L5) · [Очередь](../app/src/main/java/ru/centhis/songbook/util/DeleteSongUtil.java#L17) |
| Изображения аккордов | `filesDir/chords` и `filesDir/ukuleleChords`. Чтение привязано к локальным именам GIF и PNG. Есть путь загрузки отсутствующих диаграмм. [Пути](../app/src/main/java/ru/centhis/songbook/activities/MainActivity.java#L83) · [Рендеринг](../app/src/main/java/ru/centhis/songbook/activities/TextSongActivity.java#L485) |

- **AmDm.** Поиск и извлечение текста выполняют задачи на `AsyncTask` с Jsoup. Сценарий зависит от разметки сайта. [Поиск](../app/src/main/java/ru/centhis/songbook/parsing/SearchAmDmTask.java#L45) · [Разбор песни](../app/src/main/java/ru/centhis/songbook/parsing/ParseAmDmTask.java#L49)
- **5lad.** Рабочая цепочка получает HTML через WebView с JavaScript-интерфейсом и разбирает результаты Jsoup. Каталог обращается к элементам по позиционным индексам. В `Search5ladTask` есть импорт ChromeDriver, который следует проверить при удалении Selenium. [Каталог](../app/src/main/java/ru/centhis/songbook/activities/SearchActivity.java#L183) · [Загрузка песни](../app/src/main/java/ru/centhis/songbook/activities/AddSongActivity.java#L106) · [Импорт](../app/src/main/java/ru/centhis/songbook/parsing/Search5ladTask.java#L13)
- **Dropbox.** Вход использует SDK и OAuth. Синхронизация из настроек обрабатывает очередь удаления, рекурсивно перечисляет удалённые файлы и сопоставляет их с локальными путями в `filesDir`. Клиент выполняет загрузку и выгрузку через отдельные `AsyncTask`. [Авторизация](../app/src/main/java/ru/centhis/songbook/dropbox/DropboxActivity.java#L85) · [Вызов](../app/src/main/java/ru/centhis/songbook/activities/SettingsActivity.java#L68) · [Синхронизация](../app/src/main/java/ru/centhis/songbook/dropbox/DbxUtil.java#L47) · [Рекурсия](../app/src/main/java/ru/centhis/songbook/dropbox/ListFolderTask.java#L41)

## Риски и регрессии

| Приоритет | Что видно в коде | Как проверить исправление |
| --- | --- | --- |
| Критический | Кнопка [`clear`](../app/src/main/res/layout/activity_settings.xml#L194-L198) передаёт весь `filesDir` в рекурсивное удаление, включая каталог песен. [Обработчик](../app/src/main/java/ru/centhis/songbook/activities/SettingsActivity.java#L164) · [Удаление](../app/src/main/java/ru/centhis/songbook/util/DeleteSongUtil.java#L34) | На временном каталоге очистка удаляет только кэш. Текст, MP3, JSON и настройки остаются. |
| Высокий | Dropbox сравнивает локальные файлы с первой страницей списка. Для отсутствующих в ней записей выполняется загрузка с перезаписью. Различия файлов одинакового размера пропускаются. Состояние синхронизации разделяют статические списки, счётчик и таймеры. [Список](../app/src/main/java/ru/centhis/songbook/dropbox/DbxUtil.java#L83) · [Сравнение](../app/src/main/java/ru/centhis/songbook/dropbox/DbxUtil.java#L129) · [Перезапись](../app/src/main/java/ru/centhis/songbook/dropbox/UploadFileTask.java#L56) | Двухстраничный удалённый список, правки одинакового размера, конфликт изменений, отмена и повтор синхронизации на тестовых данных. |
| Высокий | После ошибки чтения конструктор `Song` итерирует необязательный массив `songText`. При переносе строк последний аккорд может обратиться к элементу за пределами массива. [Чтение](../app/src/main/java/ru/centhis/songbook/data/Song.java#L26) · [Перенос](../app/src/main/java/ru/centhis/songbook/data/Song.java#L77) | Отсутствующий файл, файл без текста, текст с последней строкой-аккордом и корректная песня. |
| Средний | Каталоги зависят от статических полей `MainActivity`. Их читает фоновая загрузка Dropbox. После восстановления процесса наличие этих полей зависит от того, какой экран был создан. [Инициализация](../app/src/main/java/ru/centhis/songbook/activities/MainActivity.java#L81) · [Потребитель](../app/src/main/java/ru/centhis/songbook/dropbox/DownloadFileTask.java#L45) | После завершения процесса восстановить экран песни и настройки из предыдущего стека. |
| Средний | WebView передаёт внешнюю разметку через JS-интерфейс и предполагает фиксированные индексы. В обработчиках есть ожидание через `Thread.sleep`. [Поиск](../app/src/main/java/ru/centhis/songbook/activities/SearchActivity.java#L183) · [Импорт](../app/src/main/java/ru/centhis/songbook/activities/AddSongActivity.java#L106) | Разбор сохранённых HTML, пустой ответ, изменение разметки, сетевой сбой, отмена и выход с экрана. |
| Средний | Освобождение проигрывателя и остановка таймеров вызываются из отдельных пунктов меню. Жизненный цикл требует проверки при сворачивании, повороте и системном Back. [Обработчик](../app/src/main/java/ru/centhis/songbook/activities/TextSongActivity.java#L420) | Запуск MP3 и автопрокрутки, сворачивание, возврат, уход назад. Сверить состояние воспроизведения и таймеров. |

В исходной версии тесты проверяли арифметику и имя пакета. Рабочая ветка добавляет проверки чтения, сохранения, аккордов и классификации строк. Остальные сценарии из таблицы требуют отдельных проверок. [Тесты песен](../app/src/test/java/ru/centhis/songbook/SongTest.java) · [Инструментальный тест](../app/src/androidTest/java/ru/centhis/songbook/ExampleInstrumentedTest.java#L21)

## Целевая структура при переходе на Kotlin

```mermaid
flowchart LR
    ui["Activity + XML<br/>View Binding"] --> vm["ViewModel<br/>состояние экрана"]
    vm --> songs["SongRepository"]
    vm --> search["SongSearch"]
    vm --> sync["DropboxSync"]
    songs --> fs["Файловое хранилище<br/>прежний формат"]
    songs --> domain["Чистый Kotlin<br/>разбор и транспонирование"]
    search --> adapters["Адаптеры AmDm / 5lad"]
    sync --> songs
    sync --> cloud["Dropbox SDK"]
```

1. Снять эталон поведения Java на Android 12. Добавить небольшие обезличенные фикстуры для имеющихся файлов, свойств JSON и HTML. Исправить очистку кэша и сбои чтения под регрессионными тестами.
2. Вынести разбор текста, перенос и транспонирование в чистый Kotlin. Оставить Java-вызовы через совместимый интерфейс и сравнивать результат с ожидаемым выводом на фикстурах.
3. Перенести обход и изменение локальных файлов в репозиторий с путями от контекста приложения. Сохранить прежние дерево и формат. Передавать между экранами идентификатор песни вместо сериализованного объекта с абсолютным путём. Для файловых операций использовать диспетчер ввода-вывода.
4. Переводить экраны по одному. Сохранить XML и навигационные сценарии на время миграции. Ввести View Binding для ссылок на элементы и ViewModel с наблюдаемым состоянием там, где экран выполняет загрузку или редактирование.
5. Отделить получение HTML от его разбора. Переписать сетевые задачи на отменяемые корутины, закрыть контракт ошибок и жизненного цикла. Для Dropbox отдельно покрыть очереди, страницы результатов и политику конфликтов. Ручной запуск синхронизации сохранить до решения о фоновых задачах.
6. Проверить обновление поверх подписанной тем же ключом сборки с тестовой коллекцией на физическом Android 12, API 31. Сверить сохранность файлов и настроек, навигацию, редактирование, поиск, аудио и Dropbox на тестовом аккаунте. Новые `compileSdk` и `targetSdk` проверять отдельно от повышения `minSdk` до 31.
