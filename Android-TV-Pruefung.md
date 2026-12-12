# Dolos: Prüfung vor einem Android-TV-Release

**Ein erfolgreicher Gradle-Lauf allein reicht nicht.** Build 351 hatte gültige APKs und bestand lokale Activity- und Browser-Tests. Die veröffentlichte TV-Datei enthielt aber eine veraltete Variantenseite, die nicht zum gepackten JavaScript passte. Die Menülogik starb beim Start; WLAN und Bluetooth blieben durch ihre direkten HTML-Links bedienbar.

## 1. Immer die konkreten Release-Dateien prüfen

- Den vollständigen Quellstand und die SHA-256-Werte beider zu veröffentlichenden APKs festhalten. Jedes erneute Bauen kann andere Dateien erzeugen.
- Auf genau diese Dateien ausführen: **python tools/verify_dolos_apk.py Dolos-TV.apk Dolos-Remote.apk**. Die Prüfung liest Dateien aus dem APK-ZIP, nicht aus app/src/main. Separate Regressionstests: **python tools/test_verify_dolos_apk.py**.
- In einem Browser- oder Android-Test die Ressourcen **aus beiden gebauten APKs** laden. Echte DOM-Ereignisse verwenden. Spielstart, Store, Suche, Einstellungen, Kontrollzentrum und Energie müssen die erwartete interne Aktion auslösen. Keine Ersetzung der zu prüfenden JavaScript-Bindings durch Test-Dummys. In der Testumgebung nur ungefährliche Hosts/Fake-Antworten nutzen.
- Android-Unit-Tests für TV mit Filmpaketen, TV ohne Filmpakete und Remote prüfen. Bei TV mit Paketen alle acht vollständigen Sets und die neutrale Ersatzanimation verifizieren. Paketkennung, Versionscode und bestehendes Signaturzertifikat mit dem vorherigen öffentlichen Update vergleichen.

## 2. Android-TV-Abnahme

Auf einer repräsentativen Android-TV-Umgebung oder einer ausdrücklich freigegebenen echten Box prüfen. Fernbedienung **und** Controller getrennt testen, nicht aus Mausbedienung ableiten. Einer neuen Installation auch ein In-Place-Update von der zuletzt ausgelieferten Version gegenüberstellen.

| Prüfreihenfolge | Soll |
|---|---|
| Kalt starten und auf den ersten bedienbaren Bildschirm warten | Startfilm endet; Spiele und Store sind benutzbar. Keine leere Oberfläche oder versteckter Fokus. |
| Links/Rechts und OK/A auf Spiele | Jeweils die beabsichtigte Kachel, ruhige Fokusbewegung, kein Layoutsprung; OK/A löst genau die Aktion der gewählten Kachel aus. |
| Store, Suche und Aktionen | Gezielte Auswahl möglich. Zurück kehrt zum vorherigen Spiel oder Eintrag zurück. |
| Menü/Start und Zurück/B | Kontrollzentrum und Studio vollständig erreichbar, vor und nach einem Spieleinstieg. Sitzung nur fortsetzen, wenn eine fortsetzbare Sitzung vorliegt. |
| Spiel starten und In-Game-Menü bedienen | Normaler Spielstart ohne OK-Plakette. Kurzer Tastendruck bleibt beim Spiel; konfigurierte Haltegeste öffnet Dolos. Nur angebotene Spielfenster auswählbar. |
| WLAN/Bluetooth und Zurück | Die Android-Seite geht auf. Zurück erhält den Dolos-Fokus. Keine eigenständige Änderung der Funk-Einstellungen. |
| Energie → Konsole schließen | Die zur Startsitzung passende Abschaltanimation läuft. Nächster Start wählt ohne unmittelbare Wiederholung neu, solange mehrere Pakete verfügbar sind. |
| Vor und nach einem regulären Update | Profil, PC-Kopplung, eigene/Community-Filme und vorhandene Spielauswahl bleiben. Nicht deinstallieren und keine App-Daten löschen. |

In Berichten klar zwischen **APK-/Browserprüfung**, **simuliertem Android** und **physischem Gerät** unterscheiden. Fehlende Hardwareabnahme ausdrücklich offen lassen und die App nicht allein aufgrund lokaler Erfolgsmeldungen erneut als Standardupdate anbieten.
