# SmartTube Mobile

Неофициальный клиент YouTube для Android-телефонов на основе ядра
[SmartTube](https://github.com/yuliskov/SmartTube). Не связан с YouTube и Google.

## Сборка

Нужны JDK 17 или новее и Android SDK (платформы 34 и 36).

```bash
git clone --recurse-submodules <адрес репозитория>
```

```bash
./gradlew assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.

Проверка поиска на настоящем YouTube (по умолчанию тест пропускается):

```bash
./gradlew :app:testDebugUnitTest -PliveTests
```

## Обновление ядра

Код работы с YouTube находится в подмодулях `MediaServiceCore` и `SharedModules`. Их не правим,
а обновляем вместе, когда YouTube что-то меняет:

```bash
git submodule update --remote
```

Всё, что нужно старым модулям для сборки новыми инструментами, задано в корневом `build.gradle.kts`.

## Благодарности и лицензии

- [MediaServiceCore](https://github.com/yuliskov/MediaServiceCore) и
  [SharedModules](https://github.com/yuliskov/SharedModules), MIT, © yuliskov: работа с YouTube.
- [SmartTube](https://github.com/yuliskov/SmartTube), MIT, © yuliskov: образец использования ядра.

Полный текст лицензии: [NOTICE](NOTICE).
