# Инструменты и зависимости

Версии объявлены в [корневом скрипте](../build.gradle.kts), [приложении](../app/build.gradle.kts), [модуле music](../music/build.gradle.kts) и [Gradle Wrapper](../gradle/wrapper/gradle-wrapper.properties). Для Wrapper задана контрольная сумма SHA-256.

| Назначение | Прямые зависимости |
| --- | --- |
| Сборка | JDK 17, Gradle 9.6.0, Android Gradle Plugin 9.5.3, Kotlin JVM 2.5.0 |
| Android | minSdk 31, compileSdk 37, targetSdk 37 |
| Интерфейс | AppCompat 1.8.0, Material 1.14.0, RecyclerView 1.4.0, ConstraintLayout 2.2.2 |
| AndroidX | Activity 1.13.0, Core 1.19.1, Lifecycle 2.11.1 |
| Фоновые задачи | kotlinx.coroutines 1.11.0 |
| Сеть и HTML | OkHttp 5.5.1, jsoup 1.24.1, Dropbox Android SDK 8.0.2, Google Play Services Auth 22.0.0 |
| Совместимость Java API | desugar_jdk_libs_nio 2.1.5 |
| Тесты | JUnit 4.13.2, AndroidX Test Runner 1.7.0, AndroidX Test Ext JUnit 1.3.0 |

Android-модуль использует [встроенную поддержку Kotlin в AGP](https://developer.android.com/build/migrate-to-built-in-kotlin). Плагин Kotlin JVM применяется к библиотеке music. При обновлении сверяйте [совместимость AGP](https://developer.android.com/build/releases/gradle-plugin), [релизы AndroidX](https://developer.android.com/jetpack/androidx/versions) и фактически выбранные транзитивные версии.

```sh
./gradlew :app:dependencies --configuration debugRuntimeClasspath
./gradlew :app:dependencyInsight --configuration debugRuntimeClasspath --dependency okhttp
```

Локальные JAR Selenium и неиспользуемые Retrofit и конвертеры исключены. Для импорта с AmDm и 5lad.info используется jsoup. Скрытые WebView и выполнение JavaScript для этого не нужны. При targetSdk 37 отдельно проверяйте системные отступы и навигацию на новых версиях Android. Стенд с API 31 покрывает нижнюю границу.
