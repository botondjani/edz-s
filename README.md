# Edzés

Személyes, offline-first Android edzésapp. Nincs saját szerver: minden adat a telefonon van.

- **Edzésterv**: az Életem táblázatból érkezik, amit Claude ír és te hagysz jóvá, akár az appban egy koppintással;
  amit a telefonon átírsz vagy elvégzel, az visszakerül a táblázatba. Ha ugyanazt máshol is átírták, a tiéd marad, a másik javaslat lesz.
  Formátum: [`docs/edzesterv.md`](docs/edzesterv.md).
- **Négy fül**: a *Ma* a mai edzést, a következőt, a hetet (koppintásra napról napra), a mai alvást és a versenyt mutatja; az *Edzések*
  egymás alatt az indítást, a lapozható heti tervet és a korábbi edzéseket; a *Statisztika* a trendeket; az *Egészség* az alvást és
  az életjeleket. Az utóbbi kettőn elöl a lényeg áll szövegben és nagy számokkal, a diagramok és a magyarázat koppintásra nyílnak.
- **Változtatnék**: a terv bármelyik edzése két koppintással lehet másik sport, más hossz vagy más nap, vagy kihagyható; a hét hátralévő része
  egyben is átrakható. Az app előre megmutatja, mi lesz belőle, szól két egymás utáni futónapnál, kerüli a megszokott focinapot, a jó napon lévő edzéshez nem nyúl, és csak jóváhagyás után ír.
  Aznap visszavonható. Az elmaradt edzést az app felajánlja egy olyan napra, ahova befér.
- **Megjelenés**: világos, sötét vagy a telefon szerint (Beállítások teteje). A widgetek mindig a telefon témáját követik.
- **Személyes fájl**: JSON, amit a Beállítások → Mentés és visszaállítás oldalon lehet betölteni (`edzesProfil`, `name`, `maxHr`, `roller`, `race`, `todos`, `bests`).
  Csak a telefonon tárolódik; a kódban és az APK-ban nincs személyes adat.
- **Edzés indítása** (Edzések fül): a futás, a bringa és az úszás egy koppintás, a többi a „Más edzés” alatt nyílik le. Indítás után öt
  másodperc visszaszámlálás van (átugorható). Futás / Kerékpár élő idővel, távval, tempóval és pulzussal, GPS-szel rögzítve; Úszás idővel, a táv a végén írható be;
  bármelyik sport utólag is beírható;
  Foci GPS-szel, utána hőtérképpel; két beépített otthoni erősítő edzés;
  Súlyzós edzés sorozatnaplóval és pihenő-visszaszámlálóval; Intervall-szerkesztő (bemelegítés, N × munka idő vagy táv
  szerint + pihenő, levezetés), sablonként menthető. Magyar hangbemondás, zárolt képernyő mellett is; kilométerenként
  a km ideje, átlagtempó és a km átlagpulzusa; a képernyőn kilométerenként sáv (minél gyorsabb, annál hosszabb), legfelül a mostani kilométer eddigi átlagával; intervallnál részidők; kérésre 2,5 percenként pulzusbemondás.
  Zárolt képernyőn az értesítés mutatja az időt, a távot, a tempót és a pulzust. A végén (és a részletekben) egy mondat veti össze a tervet azzal, ami lett.
  Tempócélnál emelkedőn nem sürget, lejtőn nem fékez; folyamatos futásnál Z2-től akkor sem sürget, ha lassabb vagy (résztávnál és tempószakasznál igen).
  A terv végén az edzés nem áll le: hang jelez, a képernyő sárgára vált és „+2:15” formában méri a ráadást, amíg be nem fejezed; öt percenként be is mondja.
  Köredzés: a tervezett edzés „▶ Körökben” gombjával a gyakorlatok körönként váltakoznak.
- **Görgő** (a Beállításokban kapcsolható be: „Van görgőm”; mechanikus, hat fokozat, mérés nélkül): könnyű tekerés időre vagy távra, 4×4 intervall vagy csak indítás. Az app
  a célzónához és a terephez fokozatot ajánl, a pulzus eltérésekor arrébb lép, és az edzés utáni értékelésből tanul. A táv és
  a sebesség becslés a pulzusból (anélkül a fokozatból). Virtuális túra: GPX-fájlból vagy egy korábbi edzés útvonalából,
  térképpel és magassági metszettel. Négy kész útvonal van benne (Tihany, Velencei-tó, János-hegy, Alpe d'Huez; útvonal: brouter.de,
  adat: © OpenStreetMap-közreműködők, ODbL). Több túra is futhat, mindegyik onnan folytatódik, ahol abbamaradt. Videó mellé kis lebegő
  ablak (kép a képben). A Stravára virtuális tekerésként (`VirtualRide`) megy, ha azt nem fogadja el, beltériként.
- **Verseny** (Ma fül): mennyi van hátra, a felkészülés hétről hétre oszlopokban, a heti cél és ami még hiányzik belőle, és hol tartasz a havi úszás-, bringa- és futáscélban; jel mutatja, hol tartanál egyenletes tempóval.
  A bringánál az idő számít, mert a görgő távja becslés. Megadható a Beállításokban, vagy jöhet a táblázatból havi célokkal.
- **Widgetek**: Verseny, Visszaszámláló, Hogy vagy ma?, Mai edzés, Heti haladás, Gyorsindítás. A Beállítások → Widgetek oldalról is kitehetők.
- **Úszás terv szerint**: a tervezett méter edzés közben látszik, a végén előre be van írva, és átírható.
- **Görgő időre**: a megadott időhöz ajánl útvonalat, és mindegyiknél kiírja, kb. meddig jutsz vagy mikor érsz a végére.
- **Nagy számok**: futásnál, bringánál és sétánál oldalra húzva csak a tempó és a táv, a pulzus és a zóna, vagy a részidők látszanak.
- **Automatikus szünet** (kikapcsolható; futás, bringa, séta): ha 5 másodpercig állsz, az óra megáll, induláskor folytatja. Pihenő közben az óra megy.
- **Erősítés**: a sorozatnál látszik a legutóbbi alkalom és egy javaslat a mai ismétlésszámra; a tervet nem írja át.
- **Saját rekordok** (Statisztika): leggyorsabb 1, 5, 10 km, leghosszabb távok, gyakorlatonként a legjobb sorozat. Edzés után jelzi az újat, de csak
  ha biztos: ha egy útvonal nélküli korábbi futás gyorsabb lehetett, nem állítja.
- **Alvás a táblázatba**: a táblázat scriptjét egyszer ki kell egészíteni, lásd [`docs/tabla-script.md`](docs/tabla-script.md).
- **Élő pulzus**: Bluetooth LE pulzusszolgáltatásból (mellkaspánt, vagy pulzust megosztó karkötő). Fitbit Airnél a
  Google Health appban: Kapcsolatok → eszköz → Share heart rate → Get started. Beállítások → „Pulzusmérő próba”
  edzés nélkül megmutatja, megtalálja-e az app.
- **Health Connect**: az órával (Fitbit / Google Health) mért edzések, pulzus, táv, útvonal átvétele; automatikus
  párosítás a napi tervvel. Ha ugyanazt az edzést az app is mérte, a kettőt összevonja. Úszásnál a pulzust az óra adja.
- **Egészség** (minden kártya megnyitható részletekért): alvásszakaszok, alvásrend, nyugalmi pulzus, HRV, légzésszám, VO₂max, testsúly és napi energia a Health
  Connectből (utolsó 30 nap), a saját szokásos sávhoz mérve. Az alváspontszám saját számítás. Könnyebb napot csak akkor
  javasol, ha legalább két mai jel szól mellette; a tervet csak gombnyomásra
  könnyíti, és vissza is vonható.
- **Strava**: kétirányú szinkron duplikáció-szűréssel (feltöltés előtt mindig ellenőrzi, nincs-e már időben átfedő edzés
  a Stravában; ha a Stravában dupla edzést lát, figyelmeztet). A súlyzós edzés a Strava erőedzés-nézetébe kerül:
  sorozatokkal és izomtérképpel (a magyar gyakorlatnévből, vagy a terv `strava_exercise` mezőjéből); a leírásba csak a
  megdolgozott testtájak kerülnek, a gyakorlatok és súlyok az appban maradnak.
- **Pulzuszónák**: a Beállításokban megadott max pulzus 65, 78, 85 és 92%-ánál kezdődik a Z2, Z3, Z4 és Z5; edzés közben látszik az aktuális zóna, és ha a szakasznak
  célzónája van (pl. `"target": "Z2"`), az app szól, ha tartósan kilépsz belőle.
- **Edzés részletei**: útvonal OpenStreetMap-térképen (az appból, a Health Connectből vagy a Stravából), tempó- és pulzusgörbe, zónaidők, részidők / sorozatok.
- **Statisztika** (külön fül): terhelés és regeneráció egymás mellett, táv és emelkedés sportonként, könnyű–intenzív
  arány, heti edzésidő sportonként, heti zónaidők, edzettség–fáradtság görbe (erősítésnél perc × nehézség).
- **Elemzés Claude-dal**: egy gombbal elemzésre kész edzésnaplót (heti összesítő, edzések, terv) oszt meg a Claude appnak
  vagy másol a vágólapra.
- **Mentés / visszaállítás**: teljes adatbázis egy JSON fájlban (Claude-nak is feltölthető elemzésre).

## Telepítés

1. GitHub → **Actions** → legutóbbi „APK build” futás → **edzes-apk** letöltése (a `main` ágon a **Releases → latest**
   alatt közvetlenül is ott az `edzes.apk`).
2. Telepítsd a telefonra (ismeretlen forrás engedélyezése kell).

### Állandó aláíró kulcs (egyszeri beállítás, ajánlott)

Enélkül minden build más kulccsal készül, ezért frissítéskor előbb törölni kellene az appot (az adatokkal együtt).
Saját gépen generálj egy kulcsot:

```bash
keytool -genkeypair -keystore edzes.jks -alias edzes -keyalg RSA -keysize 2048 -validity 20000 -dname "CN=Edzes"
```

```bash
base64 -w0 edzes.jks
```

Majd a GitHub repóban: **Settings → Secrets and variables → Actions** alatt vedd fel a `KEYSTORE_BASE64` (a base64 kimenet)
és a `KEYSTORE_PASSWORD` (a megadott jelszó) titkokat. A `edzes.jks` fájlt őrizd meg.

## Betűtípus

Barlow Semi Condensed (SIL Open Font License, [`docs/barlow-OFL.txt`](docs/barlow-OFL.txt)).

## Beállítás (az appban: Beállítások)

**Health Connect** – „Engedélyek megadása”. A Google Health (Fitbit) appban is legyen bekapcsolva a Health Connect
szinkron. Az első útvonalas edzés feltöltésekor a Health Connect külön rákérdez az útvonalra: válaszd a
„Minden útvonal engedélyezése” lehetőséget, onnantól automatikus. Csak az engedélyezés előtti 30 nap edzései látszanak.

**Strava**
1. <https://www.strava.com/settings/api> → saját API alkalmazás létrehozása (név, weboldal tetszőleges).
2. *Authorization Callback Domain*: `localhost`
3. A *Client ID* és *Client Secret* beírása az appba → „Összekapcsolás”.
4. A Google Health → Strava közvetlen szinkront kapcsold ki, különben dupla edzések keletkezhetnek.

Automatikusan csak az összekapcsolás utáni edzések mennek fel; a régebbiek és a séták kézzel (vagy kapcsolóval).
Az appban mért edzés feltöltésével az app legfeljebb fél órát vár, hogy az óra pulzusadata megérkezzen a Health Connectbe
(élő Bluetooth-pulzussal azonnal megy). Az Edzések fülön kézzel is feltölthető.

## Elemzés Claude-ban

Statisztika → „Megosztás Claude-dal” (vagy „Másolás”, és beillesztés egy beszélgetésbe). Kiegészítésként a claude.ai Strava connectora
is használható.

## Fejlesztés

```bash
./gradlew testDebugUnitTest assembleRelease
```

A tesztek JVM-en futnak (Robolectric); a füstteszt képernyőképei: `app/build/outputs/roborazzi/`.
