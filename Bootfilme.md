# Start und Abschalten auf Dolos TV

Dolos TV wählt beim Start ein vollständiges Paket. Beim Laden bewegt sich das Motiv des letzten Bilds leise weiter. **Energie → Konsole schließen** spielt den zugehörigen Abschaltfilm und beendet die App. Nach einem Absturz startet Dolos mit einer neuen Auswahl. Es spielt keinen nachgeholten Abschaltfilm.

Bereits gewählte Filme haben Vorrang. Unter **Einstellungen → Darstellung → Start und Abschalten** lassen sich „Zufälliges Medley“ und „Passend zum Startfilm“ wieder aktivieren. Bei einer Vorschau bleibt die Reihenfolge erhalten. Ohne eingebundene Pakete gilt der kurze Dolos-Logo-Film als Standard. Orbit und Community- oder eigene Filme bleiben verfügbar. Eine zuvor gewählte Mythologie-Animation wird auf den Standard zurückgesetzt.

## Auswahl

Die Historie gilt für die Konsole. Bei mindestens zwei verfügbaren Paketen hat das zuletzt gewählte Paket Gewicht null. Für die anderen ergibt sich das Gewicht aus `1 + ln(1 + Alter)`. Das Alter zählt zwischenzeitliche Starts und wächst bis zur Obergrenze eines 64-Bit-Zählers. Noch nie verwendete Pakete erhalten als Anfangsalter die doppelte Zahl der verfügbaren Pakete. Die Gewichte werden für jede Ziehung neu normiert.

Der Launcher schreibt Sitzungskennung, Auswahl und Zähler vor der Wiedergabe synchron. Der Prozess hält das Paket bis zum Ende der Sitzung fest. Profilwechsel und erneutes Erstellen einer Activity ziehen keinen neuen Film. Die manuelle Abschaltwahl des Startprofils gilt auch nach einem Profilwechsel. Bei Decoderfehlern greift ein kurzer Kompatibilitätsfilm mit dem Dolos-Logo. Eine nicht abspielbare Ladeschleife lässt das Haltebild stehen. Betroffene Pakete werden bis zur nächsten Build- oder Medienrevision aus der Auswahl genommen.

## Pakete beim Bauen einbinden

Der Quellbaum enthält keine zusätzlichen Filmpakete. Ohne Gradle-Option enthält der Standard-Build keine zusätzlichen Medleys. Die Option `dolosPacks` gilt ausschließlich für die TV-Variante `nonRoot`. Die Medien und das Manifest liegen außerhalb des Checkouts. Nur Material verwenden, für das die nötigen Rechte vorliegen.

Pro ID werden drei MP4-Dateien mit H.264 Main 3.2, 1280 × 720, 60 Bildern/s und AAC-LC Stereo 48 kHz sowie eine PNG-Datei mit dem letzten Startbild benötigt. Die Schleife enthält eine stumme Tonspur. Ein Beispiel für das JSON-Manifest mit relativen Pfaden und Platzhaltern für die SHA-256-Werte folgt.

```json
{
  "1": {
    "medley": ["intro.mp4", "<sha256>"],
    "after": ["loop.mp4", "<sha256>"],
    "down": ["outro.mp4", "<sha256>"],
    "hold": ["hold.png", "<sha256>"]
  }
}
```

Der Import braucht Python 3 und FFmpeg. Er prüft die Quellhashes und dekodiert die Dateien. Unvollständige oder unlesbare Pakete werden als Ganzes übersprungen. Die Zahl der importierten Pakete vor dem Bauen kontrollieren. Für jede Revision einen neuen Zielordner wählen. Anschlüsse, Inhalt und Ton vorher separat prüfen.

```sh
python tools/boot_packs.py prepare ../manifest.json ../medien ../pakete
./gradlew -PdolosPacks="$PWD/../pakete" :app:testNonRootDebugUnitTest :app:assembleNonRootDebug
python tools/boot_packs.py audit ../pakete app/build/outputs/apk/nonRoot/debug/app-nonRoot-debug.apk
```

Unter Windows `gradlew.bat` und einen absoluten Pfad für die Gradle-Option verwenden. Für einen unabhängigen Kontrollbuild in einem zweiten Checkout ohne Gradle-Option die Aufgaben `:app:testNonRootDebugUnitTest`, `:app:testRemoteDebugUnitTest`, `:app:assembleNonRootDebug` und `:app:assembleRemoteDebug` ausführen. Der Prüfaufruf mit `--public` kontrolliert einen Build ohne Zusatzpakete auf versehentlich enthaltene Medien. Ein TV-Release mit Filmpaketen wird ohne diesen Schalter geprüft.

Die APK muss für den eingebauten Updater höchstens 256 MiB groß sein. Vor einer Veröffentlichung Paketname, höheren Versionscode, Signatur und Prüfsumme kontrollieren. Das [Release-Verfahren](README.md#neue-version-veröffentlichen) benennt beide APKs und das PC-Archiv für die Updateprüfung.
