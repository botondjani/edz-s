# Alvás az Életem táblázatba

Az app minden szinkronnál elküldi az utolsó 14 nap alvását az `alvas` tömbben, naponként egy sorral. Ahhoz, hogy a táblázatba
is bekerüljön, a táblázat scriptjét egyszer ki kell egészíteni. A táblázatban:

1. **Bővítmények → Apps Script**.
2. A fájl végére másold be ezt (az „Alvás” lapot magától létrehozza):

```js
function alvasMentes(sorok) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const mezok = ['datum', 'elalvas', 'ebredes', 'ora', 'pont', 'mely', 'rem', 'nyugalmi', 'hrv'];
  let lap = ss.getSheetByName('Alvás');
  if (!lap) {
    lap = ss.insertSheet('Alvás');
    lap.appendRow(['Dátum', 'Elalvás', 'Ébredés', 'Alvás (óra)', 'Pont', 'Mély (perc)', 'REM (perc)', 'Nyugalmi pulzus', 'HRV (ms)']);
    lap.setFrozenRows(1);
    lap.getRange('A:C').setNumberFormat('@');   // szövegként, hogy a dátum egyezzen
  }
  const napok = lap.getRange(1, 1, lap.getLastRow(), 1).getDisplayValues().map(r => r[0]);
  sorok.sort((a, b) => a.datum < b.datum ? -1 : 1).forEach(s => {
    const ertekek = mezok.map(m => s[m] === undefined ? '' : s[m]);
    const i = napok.indexOf(s.datum);
    if (i < 0) { lap.appendRow(ertekek); napok.push(s.datum); }
    else lap.getRange(i + 1, 1, 1, ertekek.length).setValues([ertekek]);
  });
}
```

3. A `doPost` függvényben, a kulcs ellenőrzése után add hozzá az alábbi sort. Az `adat` helyére az a változónév kerüljön, amelyikbe a
   script a beérkezett JSON-t olvassa (`const … = JSON.parse(e.postData.contents)`):

```js
if (adat.alvas) alvasMentes(adat.alvas);
```

4. **Telepítés → Telepítések kezelése → ceruza → Verzió: Új verzió → Telepítés**. Így a cím ugyanaz marad. Az „Új telepítés”
   új címet adna, azt a telefonon is át kellene írni.
5. Az appban Szinkronizálás; az „Alvás” lapon megjelennek a napok.

Mezők: `datum` (az ébredés napja), `elalvas`, `ebredes` (óó:pp), `ora`, `pont` (az app saját, szigorú pontszáma), `mely`, `rem` (perc),
`nyugalmi` (pulzus), `hrv` (ms). Ami nincs meg, üresen marad.
