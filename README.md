# 🌤️ 3D Weather & Outfit Companion (Android)

Minimalistická aplikace na počasí s **Material You** designem a interaktivní **3D postavou**, která ti jedním pohledem ukáže, co si obléct na aktuální den, cestu do práce nebo konkrétní časové okno.

> **Stav projektu:** Aktivní vývoj · zaměřeno na čisté UX, spolehlivé předpovědi z Open-Meteo a hladké propojení s widgetem na domovské obrazovce.

---

## ✨ Hlavní funkce

* **Interaktivní 3D postava v centru dění**
  * Plně otočná dotykem (360°) s přirozeným návratem.
  * Dynamické zobrazení oblečení a doplňků (např. deštník) podle nejhorší předpovědi ve zvoleném intervalu.
  * Spolehlivé udržení renderu i po návratu aplikace z pozadí (`onPause` / `onResume`).

* **Tři přehledné režimy zobrazení**
  * **`MINIMAL`:** Zenový vzhled s jednoduchým jednobodovým posuvníkem ukotveným na *Now*.
  * **`DETAILED`:** Dvoulopcový spodní panel — vlevo přehled teploty, srážek a doporučení, vpravo **kruhový 24hodinový ciferník** pohodlně ovladatelný palcem (včetně přechodu přes půlnoc, např. `23:00 – 06:00 · 7h`).
  * **`AUTO`:** Živá poloha a aktuální hodina se skrytým posuvníkem.

* **Chytré plánování tras a dojíždění**
  * Podpora jedné polohy i dvou lokalit současně (např. *Kolín + Praha*).
  * Pravidelné denní okno (např. `08:00 – 19:00`, nastavitelné až do konce dne) s automatickým překlopením po konci intervalu.

* **Jednotná vysouvací lišta (Bottom Sheet)**
  * Čistá horní lišta jen s názvem lokace/trasy.
  * Všechna nastavení (`Minimal / Detailed`, `Auto`, uložené trasy, pravidelné dojíždění i ruční obnovení počasí) na jednom místě.

* **Widget na domovské obrazovce**
  * Bezrámečkový průhledný widget synchronizovaný s logikou aplikace přes `WorkManager` (`WidgetUpdateWorker`).
  * Automatické oříznutí prázdných okrajů bitmapy tak, aby postava vyplnila přidělenou zónu bez oříznutí hlavy, bot ani deštníku.

---

## 🧠 Jak funguje doporučení oblečení (`OutfitRecommendation`)

Aplikace vyhodnocuje oblečení dvouvrstvě podle dat z **Open-Meteo API**:

1. **Základní tepelný stav (`apparent_temperature`)** — pocitová teplota zohledňuje vítr i vlhkost:
   * `≥ 25 °C` (`THERMAL_HOT`) · `18–24 °C` (`THERMAL_WARM`) · `12–17 °C` (`THERMAL_MILD`)
   * `5–11 °C` (`THERMAL_COOL`) · `0–4 °C` (`THERMAL_COLD`) · `< 0 °C` (`THERMAL_FREEZING`)
2. **Překryv podle počasí (`weather_code` / WMO)** — doplňuje nepromokavou vrstvu, obuv, deštník nebo varování (déšť, sníh, bouřka, mlha).
3. **Pojistka pro chladný déšť:** Při `weather_code >= 51` a `apparent_temperature <= 4 °C` zůstává svrchní vrstva **nepromokavá i zateplená** (zimní bunda se nevymění za tenkou pláštěnku).
4. **Bezpečné fallbacky:** Při chybějícím/neznámém WMO kódu se vychází pouze z pocitové teploty; v offline režimu zůstane poslední uložený stav s nenápadným označením stáří dat.

---

## 🛠️ Tech Stack

* **Jazyk & UI:** Kotlin, Jetpack Compose, Material You
* **3D render:** Filament / SceneView
* **Data & API:** Open-Meteo API
* **Perzistence &
