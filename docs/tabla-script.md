# Az Életem táblázat scriptjének kiegészítése

Két független rész: az alvás a telefonról a táblázatba kerül, a verseny és a havi célok a táblázatból a telefonra. Mindkettőhöz egyszer kell
a scripthez nyúlni (Bővítmények → Apps Script), utána: **Telepítés → Telepítések kezelése → ceruza → Verzió: Új verzió → Telepítés**.

## Alvás a táblázatba

Az app minden szinkronnál elküldi az utolsó 14 nap alvását az `alvas` tömbben, naponként egy sorral. Ahhoz, hogy a táblázatba
is bekerüljön, a táblázat scriptjét egyszer ki kell egészíteni. A táblázatban:

1. **Bővítmények → Apps Script**.
2. A fájl végére másold be ezt (az „Alvás” lapot magától létrehozza):

```js
function alvasMentes(sorok) {
  if (!Array.isArray(sorok) || !sorok.length) return;
  try {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const mezok = ['datum', 'elalvas', 'ebredes', 'ora', 'pont', 'mely', 'rem', 'nyugalmi', 'hrv'];
    let lap = ss.getSheetByName('Alvás');
    if (!lap) {
      lap = ss.insertSheet('Alvás', ss.getNumSheets());
      lap.getRange('A:C').setNumberFormat('@');   // szövegként, hogy a dátum egyezzen
      lap.getRange(1, 1, 1, mezok.length).setFontWeight('bold')
        .setValues([['Dátum', 'Elalvás', 'Ébredés', 'Alvás (óra)', 'Pont', 'Mély (perc)', 'REM (perc)', 'Nyugalmi pulzus', 'HRV (ms)']]);
      lap.setFrozenRows(1);
    }
    const napok = lap.getRange(1, 1, lap.getLastRow(), 1).getDisplayValues().map(r => r[0]);
    sorok.sort((a, b) => a.datum < b.datum ? -1 : 1).forEach(s => {
      let i = napok.indexOf(s.datum);
      if (i < 0) i = napok.push(s.datum) - 1;
      const sor = lap.getRange(i + 1, 1, 1, mezok.length);
      const regi = sor.getValues()[0];   // ami most nem jött meg, az megmarad
      sor.setValues([mezok.map((m, k) => s[m] === undefined ? regi[k] : s[m])]);
    });
  } catch (hiba) {
    console.error('Alvás: ' + hiba);   // az edzésterv szinkronja ettől még menjen tovább
  }
}
```

3. Keress rá (Ctrl+F) az `eredmenyek` szóra: ott dolgozza fel a script az edzéseket, a kulcs ellenőrzése után. E sor elé tedd be az alábbit.
   Az `adat` helyére az kerüljön, ami a te sorodban a `.eredmenyek` előtt áll:

```js
alvasMentes(adat.alvas);
```

4. **Telepítés → Telepítések kezelése → ceruza → Verzió: Új verzió → Telepítés**. Így a cím ugyanaz marad. Az „Új telepítés”
   új címet adna, azt a telefonon is át kellene írni.
5. Az appban Szinkronizálás; az „Alvás” lapon megjelennek a napok.

Mezők: `datum` (az ébredés napja), `elalvas`, `ebredes` (óó:pp), `ora`, `pont` (az app saját, szigorú pontszáma), `mely`, `rem` (perc),
`nyugalmi` (pulzus), `hrv` (ms). Ami nem jön meg, annál a korábbi érték marad, ha volt.

## Verseny és havi célok a telefonra

Enélkül is működik: a versenyt az appban kézzel is meg lehet adni (Beállítások → Verseny), de ott csak egy heti cél van. A táblázatból minden
hónap a saját célját kapja, és ha ott átírsz valamit, a következő szinkron átviszi. Az „Ironman” lapot a feliratai alapján olvassa.

1. A fájl végére:

```js
function versenyAdat() {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const lap = ss.getSheetByName('Ironman');
  if (!lap) return null;
  const sorok = lap.getDataRange().getValues();
  const sor = cim => sorok.find(r => String(r[0]).trim().startsWith(cim)) || [];
  const nap = d => d instanceof Date ? Utilities.formatDate(d, ss.getSpreadsheetTimeZone(), 'yyyy-MM-dd') : null;
  const szam = v => typeof v === 'number' ? v : parseFloat(String(v).replace(/\s/g, '').replace(',', '.')) || 0;
  const date = nap(sor('Versenynap')[1]);
  if (!date) return null;
  const teljes = String(sor('Táv')[1]).trim() === 'Teljes';
  const months = {};
  let terv = -1;
  sorok.forEach((r, i) => { if (terv < 0 && String(r[0]).startsWith(teljes ? 'Havi terv, teljes' : 'Havi terv')) terv = i; });
  for (let i = terv + 2; terv >= 0 && i < sorok.length && sorok[i][0] instanceof Date; i++) {
    months[nap(sorok[i][0]).slice(0, 7)] = { swimKm: szam(sorok[i][4]), bikeMin: szam(sorok[i][5]), runKm: szam(sorok[i][6]) };
  }
  return {
    name: 'A VERSENY NEVE', date: date, test: nap(sor('Próba fél')[1]), months: months,
    legsKm: [szam(sor('Úszás (km)')[6]), szam(sor('Bringa (perc)')[6]), szam(sor('Futás (km)')[6])],
    goal: { swimKm: szam(sor('Úszás (km)')[2]), bikeMin: szam(sor('Bringa (perc)')[2]), runKm: szam(sor('Futás (km)')[2]) },
  };
}
```

2. Írd át benne az `A VERSENY NEVE` szöveget.
3. A `doPost` végén, ahol a válasz készül, a `terv` mellé add hozzá: `verseny: versenyAdat()`.

Az app a választ ellenőrzi; ha hibás, a szinkron „FIGYELEM, hibás sor: verseny” üzenetet ír, és a korábbi verseny marad.
