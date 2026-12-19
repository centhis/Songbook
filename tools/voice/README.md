# Проверка умной прокрутки

## Повтор на Android

Рабочее место требует Python 3, ADB и сборочного окружения проекта. Сеть и микрофон на телефоне не нужны. В рабочей копии должен быть доступен коммит [сборки 32](https://github.com/centhis/Songbook/commit/5ff0875d97674ea1230b429faee1745abdb2d2fd).

```sh
python3 tools/voice/baseline.py
./gradlew --offline -Pcompare32 :app:assembleDiagnostic :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/diagnostic/app-diagnostic.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
```

Если установка по USB отключена, оба APK можно установить через системный установщик. Варианты debug и diagnostic используют один пакет и отладочную подпись. Исторические классы генерируются в `app/build/comparison32` и входят только в тестовый APK при указании `-Pcompare32`. Для старого детектора тест восстанавливает исходный выход модели YAMNet в памяти. После `clean` нужно повторить генерацию.

Положите рядом в отдельной папке вне Git файл `audio.wav` (PCM16, моно, 16 кГц) и `song.json`. Команда `python3 tools/pull-recording.py` извлекает последний завершённый сеанс с телефона. Текст песни не пишется в запись. Минимальный пример описания для двух строк выглядит так.

```json
{
  "language": "RU",
  "words": ["первый", "луч", "новый", "день"],
  "height": 1200,
  "document": 1600,
  "lines": [[0, 1, 410, 470], [2, 3, 570, 630]],
  "labels": [[800, 0], [1450, 1], [8100, 2], [8730, 3]],
  "pauses": [[0, 800], [2000, 8100]]
}
```

- Язык выбирается из RU, EN и FR. Слова идут в порядке исполнения без аккордов. В каждой строке указаны индексы первого и последнего слова включительно с нуля, верх и низ в пикселях относительно начала документа. Разрывы между строками учитывают аккорды и интервалы. `height` задаёт высоту области чтения, `document` — полную высоту текста. Начало воспроизведения соответствует началу документа.
- Для оценки точности добавьте `labels` с парами из времени начала слова в миллисекундах и его индекса, а также `pauses` с интервалами отсутствия пения от начала включительно до конца исключительно. Если разметки нет, опустите оба поля. Скрипт покажет только количество принятых совпадений и производительность.

```sh
python3 tools/voice/replay.py "$session" --compare32
python3 tools/voice/metrics.py "$session"
```

Скрипт использует приватный кэш приложения для временных файлов. Каждый алгоритм по очереди обрабатывает весь PCM через LiteRT и три экземпляра Vosk. Результаты остаются на компьютере в `baseline.csv` и `current.csv`. Повтор без `--compare32` обновляет только второй файл. При изменении аудио, текста или разметки экрана пересчитайте обе версии. [Метрики и ограничения измерения](../../docs/smart-scroll.md).

## Данные и обучение

Только для подготовки классификатора и исследовательских миксов на компьютере использовались NumPy 2.3.5, SoundFile 0.14.0 и ai-edge-litert 2.5.0. В Android эти пакеты не нужны. Для вычисления признаков используется проверенная Gradle модель `yamnet.tflite` из `$GRADLE_USER_HOME/caches/songbook-vosk`. В обычной конфигурации кэш лежит в `~/.gradle`.

Точные пути и SHA-256 перечислены в [sources.json](sources.json). Исходные записи и тексты в Git и APK не входят. Для повтора положите следующие материалы в отдельный локальный каталог `$sources`.

- [VocalSet](https://zenodo.org/records/1193957), Wilkins, Seetharaman, Wahl и Pardo, CC BY 4.0. Архив `VocalSet.zip` содержит пение с вибрато, ровное пение и речь.
- [GuitarSet](https://zenodo.org/records/3371780), Xi, Bittner, Pauwels, Ye и Bello, CC BY 4.0. Архив `audio_mono-mic.zip` содержит микрофонные записи аккомпанемента и сольной игры.
- [Ukulele](https://freesound.org/people/iainmccurdy/packs/38906/), iainmccurdy, CC BY 4.0. Сохраните файлы предварительного прослушивания из манифеста под исходными именами. Записи отдельных нот накладываются с разной задержкой для имитации боя и перебора.
- [Basic Chord Ukulele Data](https://huggingface.co/datasets/FasaiRakphakdee/Basic-Chord-Ukulele-Data), Fasai Rakphakdee, CC BY-NC 4.0. Архив `Basic-Chord-Ukulele-Data.zip` используется только в контрольных примерах.
- [NUS-48E](https://huggingface.co/datasets/guey-khala-mari/NUS-48E), Duan, Fang, Li, Sim и Wang, *The NUS Sung and Spoken Lyrics Corpus*, APSIPA ASC 2013. Сохраните дерево `corpus` и `whisper_align` по путям манифеста. Только для некоммерческого исследования прокрутки, в обучение и подбор порогов эти песни не входят.

```sh
python3 tools/voice/prepare.py "$data" --sources "$sources"
OPENBLAS_NUM_THREADS=1 python3 tools/voice/train.py "$data"
cmp "$data/vocal-head.bin" app/src/main/assets/speech-models/vocal-head.bin
python3 tools/voice/mixes.py "$data"
for sample in guitar ukulele guitar2 ukulele2; do
    python3 tools/voice/replay.py "$data/$sample" --compare32
    python3 tools/voice/metrics.py "$data/$sample"
done
```

Для готовой папки данных `prepare.py` без `--sources` только проверяет контрольные суммы. Сценарий обучения записывает веса в папку данных. Перенос новых весов в приложение и порогов в `ScrollConfig` выполняется отдельно после проверки. Из-за различий BLAS результаты могут отличаться в младших битах.

Исполнители разделены до смешивания. В обучении участвуют восемь вокалистов и четыре гитариста, в подборе порогов и проверке ещё по два вокалиста и одному гитаристу. Для каждой части используются свои ноты укулеле. Вокал смешан с инструментами на уровнях −12, −6, 0 и +6 дБ по RMS. Добавлены чистое пение, инструменты без вокала, речь, тишина и синтезированный шум. Метки наследуются от фрагмента и могут включать короткий вдох. Окна перекрываются, поэтому число окон не равно числу независимых записей.
