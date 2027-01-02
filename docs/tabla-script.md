# Az Életem táblázat és az app közötti szinkron

A táblázat scriptje webes címen fogadja az app kéréseit. A teljes script a kulcs miatt nincs a repóban; itt csak a megállapodás van.
Scriptcsere után: a szerkesztőben egyszer futtasd az `engedely` függvényt (naptárengedély), majd
**Telepítés → Telepítések kezelése → ceruza → Verzió: Új verzió → Telepítés**. Az „Új telepítés” új címet adna.

## Mikor
Az app megnyitásakor és a terv minden módosítása után pár másodperccel (`Sync.tableSoon`), valamint minden teljes szinkronnál.

## Az app küldi
| Mező | Mi |
|---|---|
| `kulcs`, `app: "edzes"`, `tol` | azonosítás, és hogy melyik naptól kell a terv |
| `eredmenyek` | elvégzett edzések, `azonosito` szerint frissülnek |
| `valtozas` | `{azonosito, volt, kuldve, uj}`: amit a telefonon átírtál. `volt` = amit az app utoljára a táblázatban látott, `kuldve` = korábban elküldött, vissza nem igazolt változatok |
| `dontes` | `{azonosito, igen}`: jóváhagyott vagy elutasított javaslat |
| `alvas` | naponként `datum, elalvas, ebredes, ora, pont, mely, rem, nyugalmi, hrv`; a gyors szinkronból kimarad |

## A script válaszol
| Mező | Mi |
|---|---|
| `terv`, `javaslat` | az „Edzésterv” lap „Jóváhagyva” és jövőbeli „Javaslat” sorai |
| `valtozas: true` | a script érti a kétirányú módot; enélkül az app a saját módosításait csak magánál tartja |
| `verseny` | `name, date, legsKm, test, months, weeks` az „Ironman” lapról; `weeks`: hétfő → `goal, count, hours, type, note` |
| `foglalt` | a következő két hét napjai, amikor nincs 90 szabad perc egyik naptár mellett sem |
| `figyelem`, `hiba` | részleges hiba szövege; teljes hiba |

## Szabályok
- **Ami a telefonon módosult, az az érvényes.** Ha közben más is átírta a sort, az ő változata `azonosito~1` azonosítóval „Javaslat” lesz.
- Ha más kihagyta vagy törölte a sorát annak, ami a telefonon módosult vagy ott lett jóváhagyva, a script visszaállítja, és a `figyelem` mezőben szól.
- A script a Claude naptár edzéseit a tervhez igazítja (áttevés, kihagyás, új cím). Más bejegyzéshez nem nyúl. Ami nem sikerült, azt a következő szinkronnál újra próbálja.
- Egy mellékes rész hibája (naptár, alvás, verseny) nem állítja meg a tervet.
