# Edzés app: tudnivalók Claude-nak

Személyes Android edzőapp (Kotlin, Compose, Room, Health Connect, `hu.edzes`). Mit tud: `README.md`. Terv formátuma: `docs/edzesterv.md`.

## Hogyan dolgozz
- Magyarul, röviden válaszolj. Kérdezz, ha valami nem egyértelmű, és mondd ki a kompromisszumokat.
- A legkevesebb kód, ami megoldja a feladatot. Csak ahhoz nyúlj, amihez kell. Tesztelj, amíg igazolt.
- **A repó nyilvános.** Ne kerüljön bele kulcs, jelszó, script-cím, név, egészségadat vagy valódi útvonal, tesztbe sem.
- Tesztet ne hagyj ki és ne kapcsolj ki.

## Építés
- Felhős sessionben helyben nem fordul (a `dl.google.com` tiltott), a GitHub Actions épít minden pushra.
- `claude/` kezdetű ágról a képek, tesztjelentések és az APK az eldobható `proba` ágra kerülnek. `bash tools/ci.sh` kiírja az
  eredményt és letölti őket a `/tmp/p` mappába; `python3 tools/kepek.py ki.png ma statisztika-fent` egymás mellé teszi a képeket.
  Egy futás kb. 5 perc. Felületváltozásnál nézd meg a képeket átadás előtt.
- „Failed to fetch maven artifact”: átmeneti letöltési hiba, a bukott feladatot futtasd újra.

## Átadás
- **Az APK-t mindig küldd be a chatbe fájlként** (`/tmp/p/edzes.apk`), hogy kattintással letölthető legyen. Link is van hozzá: <https://github.com/botondjani/edz-s/raw/proba/edzes.apk>. A verzió `1.0.<futás száma>`.
- Csak akkor telepíthető a meglévőre, ha a `KEYSTORE_BASE64` és `KEYSTORE_PASSWORD` GitHub-titok be van állítva. Ellenőrzés:
  `apksigner verify --print-certs --min-sdk-version 28 /tmp/p/edzes.apk`, a SHA-256 eleje `6262f510`. Ha más, ne add át,
  mert csak törlés után lehetne telepíteni, és azzal elvesznének az adatok.
- A táblázat címe és kulcsa a telefonon van elmentve. `assets/tabla.json` sose kerüljön a repóba vagy itt épülő APK-ba.

## Döntések, amiket ne vonj vissza
- Négy fül: Ma, Edzések, Statisztika, Egészség. Naptár, programok és importálás nem kell.
- Az Edzések fül egyetlen oldal: indítás, terv, alatta a korábbi edzések. Elöl futás, bringa, úszás, a többi legördülőben.
- Indítás után 5 mp visszaszámlálás. Félbeszakadt edzés folytatásakor nincs.
- Az olvashatóság és a használhatóság ugyanolyan fontos, mint a funkció: kártyánként egy kérdés, elöl nagy szám és egy rövid mondat,
  a diagram és a magyarázat koppintásra nyílik; 12 sp-nél kisebb betű nincs.
- A Ma kártya plakát: nagy szám és kilógó piktogram. A verseny kártyáján a szezon szintrajza: minden hét egy oszlop a versenyig.
- Színek: a gombok sötétkékek, mert az élénk színek a sportoké (narancs = futás). Hátralévő mai edzés és gyorsindítás teli sportszínnel, a verseny
  sötétkék, az éjszaka lila-kék kártya. A `Theme.kt` és a két `colors.xml` színeit együtt kell változtatni; teli színen a szöveg legalább 4,5:1.
- Minden oldal és kártya margója 16 dp, a szöveges gomb `LinkButton` (a szöveggel egy vonalban), az egymás alatti számok egyforma oszlopokban.
- A Beállítások főoldala csak állapotot mutat, minden más a sorok mögött van. Kivétel a tetején a világos/sötét választó: azt látni akarja.
- Magyarázó szöveg nem áll kint az oldalakon: kis ⓘ gomb mögé megy (`CardTitle(info = …)`, `Info`).
- A vissza gomb előbb a Ma fülre visz, csak onnan lép ki. A Ma fülön nincs legutóbbi edzés.
- Az edzés a terv végén nem áll le: jelez, bemondja, és a terven túli részt „+” jellel méri, amíg a felhasználó be nem fejezi. Szakaszok között magától lép.
- Egyetlen szakaszból álló kardiónál nincs „Vissza” és „Tovább” gomb, mert egy véletlen koppintás eldobná a célt.
- Görgőt csak bekapcsolt „Van görgőm” mellett ajánl az app.
- Minden oldal görgetése `pageScroll`, hogy a tetején és az alján ugyanúgy, ellenállással rugózzon.
- Minden widget egy sor magas (4×1, a visszaszámláló 2×1).
- Személyes adat csak a telefonra betöltött fájlból vagy a táblázatból jön (`Profiles`).
- A terv és a táblázat két irányban szinkronizál (`docs/tabla-script.md`). Ami a telefonon módosult, az az érvényes; más változata csak javaslat.
- A terv csak jóváhagyás után változik. Könnyebb napot csak két mai jelnél javasol az app.
- Könnyű futáson a pulzus előrébb való, mint a tempó: emelkedőn és Z2-től nem sürget az app, lejtőn nem fékez. Résztávnál a tempó számít, kivéve emelkedőn.
- A pulzuszónák alsó határa a max pulzus 65, 78, 85 és 92%-a (Z2–Z5). Valódi futásokhoz van igazítva, szándékosan nem a Strava beosztása.
- Hangbemondás csak váltásnál és eltérésnél, közben a zene halkul.
- Diagram mindig beosztással. Az edzés fő adatai mindig felül, rögzítve látszanak.
- A Strava-feltöltés legyen szép és dupla nélküli. Az óra által magától érzékelt edzés felmegy, a séta nem.
- A görgő nem ad mérést, a táv és a sebesség becslés, ezt az app jelölje.
- Az erősítés-javaslat csak azonos súlyú sorozatokból számol. Bizonytalan rekordot nem jelez az app.
- Az alváspontszám szándékosan szigorú: korábban szinte mindig a maximumot adta.

## Telefonon még nem igazolt
Kis ablak videó fölött, a videó halkulása bemondáskor, a Strava elfogadja-e a virtuális tekerést, a becsült görgős táv,
térkép, Strava-feltöltés, automatikus szünet valódi futáson, alvás a táblázatban, verseny a táblázatból, a kétirányú szinkron, a widgetek kompakt alakja, a rugózás érzete és a „Kitétel” gomb.

## Ötletek, még nincs döntés
1. Kerékszenzor a görgő távjához.
