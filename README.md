# SmartTube Mobile

Неофициальный клиент YouTube для Android-телефонов на основе ядра
[SmartTube](https://github.com/yuliskov/SmartTube). Не связан с YouTube и Google.

Работает на Android 13 и новее.

## Сборка

Нужны JDK 17 или новее и Android SDK с платформами 37 и 37.1.

```bash
git clone --recurse-submodules <адрес репозитория>
```

```bash
./gradlew assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.

Отладочная сборка прокручивается заметно медленнее: Android не компилирует её заранее. Для повседневного использования
есть оптимизированная, `./gradlew assembleRelease`, её нужно подписать своим ключом. Ядро опирается на рефлексию,
поэтому после его обновления проверьте и её: что R8 должен сохранить, записано в `app/src/main/keepRules/core.keep`.

Проверки на настоящем YouTube: лента, поиск, вход (по умолчанию они пропускаются):

```bash
./gradlew :app:testDebugUnitTest -PliveTests
```

## Обновление ядра

Код работы с YouTube находится в подмодулях `MediaServiceCore` и `SharedModules`. Их не правим,
а обновляем вместе, когда YouTube что-то меняет:

```bash
git submodule update --remote
```

Собственные сборочные файлы ядра написаны под старые инструменты, поэтому модули ядра собираются
нашими файлами из папки `core-build/`, а исходники берутся из подмодулей без изменений. Версии
библиотек ядра читаются из его `constants.gradle` и обновляются вместе с ним. Если обновление
меняет список модулей или зависимостей ядра, сборка останавливается и называет изменённые файлы:
что делать дальше, описано в [core-build/README.md](core-build/README.md).

## Благодарности и лицензии

- [MediaServiceCore](https://github.com/yuliskov/MediaServiceCore) и
  [SharedModules](https://github.com/yuliskov/SharedModules), MIT, © yuliskov: работа с YouTube.
- [SmartTube](https://github.com/yuliskov/SmartTube), MIT, © yuliskov: образец использования ядра.
- [Haze](https://github.com/chrisbanes/haze), Apache 2.0, © Chris Banes: стекло в интерфейсе.

Тексты и ссылки на лицензии: [NOTICE](NOTICE).
