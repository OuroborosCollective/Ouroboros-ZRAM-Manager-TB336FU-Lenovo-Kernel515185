# Recovery und Laborgrenzen

## Aktueller Status

P5 bis P7 sind nicht freigegeben. Es gibt in dieser Arbeitsumgebung keinen
legitimen autorisierten Systemzugang zum Lenovo und keinen unabhängigen Rueckweg.
Deshalb werden keine Swap-Aktivierung, keine zusaetzliche Swapflaeche und keine
microSD-Aktion ausgefuehrt. Dieser Text ist eine Sicherheits- und Recovery-Spezifikation,
kein Protokoll eines Laborversuchs.

## Vor jeder spaeteren Freigabe

1. Isoliertes Testziel, bekanntes Build/Boot und reale/effektive UID festlegen.
2. CAP_SYS_ADMIN, SELinux und Syscall-Filter unabhaengig pruefen; ein gesetztes Bit
   allein ist keine Genehmigung.
3. Eigenes Ziel mit O_CREAT|O_EXCL und O_NOFOLLOW, Modus 0600, genau einem Hardlink,
   vollstaendiger Allokation und geprueftem Dateisystem anlegen.
4. Reserve berechnen: belegter Teil plus mindestens 512 MiB RAM; nach Reservierung
   max(8 GiB, 15 % der Zielkapazitaet) frei halten.
5. Journal, 17 feste Transaktionsschritte und einen unabhaengigen Rueckweg vor dem
   ersten swapon nachweisen. Keine Shell-Strings, keine frei waehlbaren Pfade.
6. Genau eine Operation pro Journalnummer; bei Timeout erst den Kernelzustand
   lesen, nie blind wiederholen.

## Phasen und Recovery

| Phase | Nach Prozessende oder Fehler |
| --- | --- |
| INTENT | Nur eindeutig eigene Reste untersuchen; ohne Nachweis nichts loeschen. |
| PREPARED | Header und Zielidentitaet pruefen; ohne neue Freigabe nicht aktivieren. |
| ACTIVATING | Bereits vorhandenes Ziel in Pruefung nehmen; kein zweites swapon. |
| VERIFIED_ACTIVE | Bestand, Groesse und Prioritaet zweimal lesen. |
| DEACTIVATING | Keine Loeschung oder neue Aktivierung bei unklarem Zustand. |
| INACTIVE_VERIFIED | Eigenes Artefakt und Abwesenheit unabhaengig bestaetigen. |
| RECOVERY_REQUIRED | Schreibfunktionen blockieren; offene Befunde sichtbar machen. |

Bei ENOMEM oder zu wenig freiem RAM keine Zieldatei loeschen. Bei swapon-Erfolg
ohne korrekten Readback bleibt die Wirkung ungeklaert. Nach bestaetigtem swapoff
Inode, Besitz und Ausgangskapazitaet erneut pruefen; erst dann das eigene inaktive
Artefakt entfernen und das Verzeichnis synchronisieren.

## Verbotsbereich

Keine Aktivierung auf dem produktiven Tablet ohne separaten, ausdruecklichen Auftrag.
Keine fremden Dateien, aktiven Kartenpartitionen oder produktiven Swapflaechen
veraendern. Ein Neustart ist kein Nachweis eines Rueckbaus. Die Deinstallation der
App darf niemals die einzige Steuerung einer aktiven Laborflaeche sein.
