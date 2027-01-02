# Az edzésterv formátuma

A terv az Életem táblázat **Edzésterv** lapjáról érkezik, soronként egy edzés: Dátum, Sport, Edzés (cím), Cél,
Szakaszok (JSON), Megjegyzés, Állapot, Azonosító. Az app a „Jóváhagyva” állapotú sorokat veszi át, a jövőbeli „Javaslat” sorokat
jóváhagyásra kínálja, a hibás sorra a főképernyőn figyelmeztet. A `~` jelű azonosító ütközésből keletkezett javaslat, kézzel ne írd át.
A szinkron szabályai: `docs/tabla-script.md`.

- **Cél**: szöveg. `Z1`–`Z5` esetén az app pulzus szerint vezet, tempónál (pl. `6:45–7:00/km`) tempó szerint; ha mindkettő
  van, a pulzus az erősebb. Egyszerű edzésnél ennyi elég, a Szakaszok maradhat üresen:
  ha az egyik, `·` jellel elválasztott rész maga az idő vagy a táv (`40 perc · Z2`, `8 km · 6:45–7:00/km`), az app visszaszámol és jelez a
  végén. Több mennyiségnél (`10 perc + 5 km`, `4×8 perc`) szabad edzés marad, oda Szakaszok kell.
- **Szakaszok**: JSON-lista az alábbi blokkokból. Idő másodpercben, táv méterben, súly kilogrammban.

```json
[
  { "type": "segment", "name": "Bemelegítés", "duration_s": 600, "target": "Z2" },
  { "type": "interval", "name": "Gyors", "work_m": 400, "rest_s": 90, "rounds": 6, "target": "Z5" },
  { "type": "sets", "exercise": "Fekvenyomás", "sets": 4, "reps": 8, "weight_kg": 15, "rest_s": 120 },
  { "type": "timed", "exercise": "Plank", "duration_s": 60, "sets": 3, "rest_s": 30 },
  { "type": "repeat", "times": 3, "rest_s": 90, "blocks": [
      { "type": "sets", "exercise": "Húzódzkodás", "sets": 1, "reps": "max", "rest_s": 20 },
      { "type": "timed", "exercise": "Plank", "duration_s": 45 } ] }
]
```

- `segment`: `name`, és `duration_s` **vagy** `distance_m`; opcionális `target`.
- `interval`: `work_s` **vagy** `work_m`, `rest_s`, `rounds`; opcionális `name`, `target`.
- `sets`: `exercise`, `sets`, `reps` (szám vagy szöveg: `8`, `"8-10"`, `"max"`); opcionális `weight_kg`, `rest_s`.
- `timed`: `exercise`, `duration_s`; opcionális `sets`, `rest_s`.
- `repeat`: `times`, `blocks`; opcionális `rest_s` = pihenő a körök között. Köredzésnél a benne lévő gyakorlatok `"sets": 1`.
- `sets` és `timed` blokkban opcionális a `strava_exercise` (a Strava gyakorlatazonosítója, pl. `PULL_UP_GENERIC`);
  nélküle az app a névből választ.
- **Sport**: `run`, `bike`, `indoor` (beltéri bicikli), `swim`, `strength`, `hiit`, `football`, `walk`, `other`.
- Táv alapú szakaszt GPS-szel léptet magától az app (futás, kerékpár, séta, foci), beltéri biciklinél a becsült távval.
  Úszásnál a Tovább gomb léptet, a teljes távot a végén kell beírni.
- **Beltéri bicikli** = mechanikus görgő hat fokozattal, mérés nélkül. Az app a célzónából ajánl fokozatot (Z1: 1, Z2: 3,
  Z3: 4, Z4: 5, Z5: 6, emelkedőn nehezebb), ezért itt mindig adj meg `Z`-célt, és inkább időre tervezz: a táv és a sebesség
  csak becslés a pulzusból. Kinti kerékpáros tervet a telefonon át lehet tenni görgőre, és fordítva.
