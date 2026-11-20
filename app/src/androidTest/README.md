# Testy interfejsu (Compose)

Jeden zestaw źródeł (`app/src/uiTests/java`) uruchamiany na dwa sposoby:

* **JVM (Robolectric)** — `./gradlew test` (wariant debug; w release są pomijane). Okno testowe: 360×800 dp, xxhdpi (`src/test/resources/robolectric.properties`).
* **Telefon** — `./gradlew assembleDebug assembleDebugAndroidTest`, potem zainstaluj oba APK i uruchom
  `adb -s <urządzenie> shell am instrument -w -e package com.bioos.ui com.bioos.platform.test/androidx.test.runner.AndroidJUnitRunner`.
  **Nie używaj `connectedAndroidTest`, jeśli `gradle.properties` nie ma `android.injected.androidTest.leaveApksInstalledAfterRun=true`** (inaczej Gradle odinstaluje aplikację razem z danymi).
  Uwaga (vivo/OriginOS): start aktywności testowej z aplikacji wywołuje systemowe okno „przeskoku” (AppJumpPrompt) — bez jego zatwierdzenia testy na telefonie wiszą.

Wszystkie testy chodzą na bazie Room W PAMIĘCI (`TestGraph`), z atrapą modelu AI i atrapą pobierania stron — bez sieci i bez ruszania danych użytkownika.
Przy błędzie asercji komunikat zawiera drzewo elementów ekranu (`withTree`).
