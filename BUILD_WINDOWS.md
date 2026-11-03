# Сборка на Windows

## 1. Установите инструменты

1. **JDK 17** (Temurin): https://adoptium.net/ → при установке отметьте «Set JAVA_HOME» и «Add to PATH».
   Проверка в PowerShell: `java -version` (должно быть 17 или новее).
2. **Android SDK** — проще всего через [Android Studio](https://developer.android.com/studio) (SDK Manager → *Android SDK Platform 35* и *Build-Tools 35.0.0*).
   Без Android Studio: скачайте *Command line tools for Windows*, распакуйте в `C:\Android\cmdline-tools\latest` и выполните:
   ```powershell
   C:\Android\cmdline-tools\latest\bin\sdkmanager.bat --licenses
   C:\Android\cmdline-tools\latest\bin\sdkmanager.bat "platform-tools" "platforms;android-35" "build-tools;35.0.0"
   ```
3. Укажите путь к SDK одним из способов:
   - переменная среды `ANDROID_HOME=C:\Android` (или `...\AppData\Local\Android\Sdk`, если ставили Android Studio);
   - или файл `local.properties` в корне проекта: `sdk.dir=C\:\\Android` (обратные слэши экранируются).

## 2. Соберите

```powershell
cd путь\к\With-android
.\gradlew.bat testDebugUnitTest lintDebug exportDebugApk
```

APK подписывается общим отладочным ключом из репозитория (`app/debug.keystore`) — сборка на Windows совпадает по подписи со сборкой из GitHub Actions. Первый запуск скачает Gradle 8.10.2 и зависимости (нужен интернет, 5–10 минут). Результат: `dist\RingShift-debug.apk`.
Если сервер Maven отвечает `429 Too Many Requests`, просто повторите команду — скачанное кэшируется.

Только APK без тестов: `.\gradlew.bat exportDebugApk`.

## 3. Установите на телефон

1. На телефоне: **Настройки → О телефоне → Сведения о ПО** → 7 раз коснитесь «Номер сборки» → **Параметры разработчика → Отладка по USB**.
2. Подключите кабель, на телефоне подтвердите ключ отладки.
3. `adb devices` (из `%ANDROID_HOME%\platform-tools`) — телефон должен быть в списке как `device`.
4. `adb install -r dist\RingShift-debug.apk`

Либо скопируйте APK на телефон и откройте его (см. [README.md](README.md), раздел «Установка на Samsung»).

## Типичные проблемы

| Симптом | Решение |
|---|---|
| `SDK location not found` | Задайте `ANDROID_HOME` или `local.properties` (шаг 1.3). |
| `Unsupported class file major version` / `JAVA_HOME` | Нужен JDK 17+; проверьте `java -version` и `JAVA_HOME`. |
| `License for package ... not accepted` | `sdkmanager.bat --licenses` и согласиться со всеми. |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | На телефоне стоит сборка, подписанная другим ключом (например, сделанная до появления общего ключа `app/debug.keystore`): один раз выполните `adb uninstall app.ringshift`. Сборки из этого репозитория подписаны одним ключом и дальше ставятся поверх друг друга. |
| Антивирус блокирует Gradle | Добавьте папки проекта и `%USERPROFILE%\.gradle` в исключения. |
