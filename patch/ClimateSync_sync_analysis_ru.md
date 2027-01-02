# ClimateSync × Earth Platform: разбор синхронизации погоды и климата

Дата разбора: 02.01.2027. Репозиторий `Khim-khaos/test111`, мод `project/climatesync` (1.0.0), лог `docs/log/latest.log` (сессия 20:05–20:16), моды из `mods/` декомпилированы (Twistermill 0.2.0-beta.5, Create: Atmospherics 2.1.1, Earth Platform 0.1.0-beta.99, Project Atmosphere 0.9.1.2).

Мир: `earthplatform:cubic`, игрок `Dev` в точке (1543214, 79, −4344477) — Лиссабон, Португалия (lat 38.841, lon −9.082, высота 26 м), базовая температура CHELSA 16.44 °C, сезон Serene Seasons — ранняя весна, день 1.

---

## 1. Что видно в логе

| Момент | Биом под игроком | Суточный ход | Сезон | Воздух ClimateSync | Термометр AW | Cold Sweat HUD |
|---|---|---|---|---|---|---|
| 20:09:22 | `plains` (осадки) | +5.57 °C | −4.37 °C | 17.98 °C | нет | 18 |
| 20:09:38 | `savanna` (без осадков, «тропический») | +8.55 °C | 0.00 °C | 26.53 °C | 26.5 | 25 |
| 20:10:05 | `savanna` | +8.55 °C | 0.00 °C | 26.5 °C | 26.5 | 25 |

За 16 секунд **на одном и том же месте** температура изменилась на +8.6 °C — потому что биом под игроком сменился, а ClimateSync берёт из биома и размер суточного хода, и «тропичность».

Ветер во всех пяти диагностических строках одинаков: `baseSpeedMps=5.190`, угол `7.878°`, `heightFactor=0.350`, итог `speed=1.821 м/с`. Это не живой ветер, а «прогноз», который пересчитывается раз в игровой день.

Счётчики хуков (20:10:05): `airC replaced=209 original=0`, `sampleWindReplaced=606 sampleWindOriginal=58`, `windToReplaced=0`, `clientOriginal=226` — сервер получает значения ClimateSync, клиент — свои собственные. `twistermillCubicSamples=0 twistermillOriginalFallbacks=0` — мост к Twistermill за сессию не сработал ни разу.

---

## 2. Причины (по коду)

### 2.1. В кубическом мире живут три разных ветра

| Кто | Откуда ветер | Где считается |
|---|---|---|
| **ClimateSync, сервер** | синтетический «прогноз» Project Atmosphere: `windWeek()` берёт типичную скорость широтного пояса (5.5 м/с для 30–60°) и направление пассатов/западных ветров, умножает на дневной фактор `0.9 + 0.1·cos(...)`. Реальные данные Project Atmosphere не используются — только контейнер `ForecastRegion`. Затем высотный профиль (`surfaceFraction = 0.35` у земли) и рельеф. | `AtmosphereEngine.applyProjectAtmosphereWind`, `ProjectAtmosphereBridge.windWeek` |
| **Create: Atmospherics, клиент** | собственное поле AW: глобальный дрейф облаков Simple Clouds (`ExternalWeatherCompat.sample` → `simpleCloudsSpeed × simpleCloudsDirection`). | `WindsSim.Simulation.sampleOwnAir` |
| **Create: Atmospherics, сервер** | подменяется миксином ClimateSync на ветер из п. 1. | `WindsSimSimulationSampleMixin` |
| **Twistermill** | свой `AtmosphereWindProvider` → Project Atmosphere; в `earthplatform:cubic` он отвечает `unsupported-dimension` (ветер = 0). Мост ClimateSync (`TwistermillAtmosphereWindProviderMixin`) в логе не вызывался. | `TwisterWeatherService` → `AtmosphereWindProvider.sample` |

Почему так получилось: миксины ClimateSync намеренно пропускают клиент (`if (level.isClientSide) return sample;`), потому что `EarthTemperature.hasEarth(level)` на клиенте всегда `false` — генератор Earth Platform есть только на сервере. Канал синхронизации при этом есть и работает (`AtmosphereSyncPayload` каждые 20 тиков кладёт снимок в `ClientAtmosphereCache`), но **его никто не читает**.

Что видит игрок:
- **анемометр и флюгер** (CCR-показания в очках Create, вращение) считаются в `AnemometerBlockEntity.tick()` / `WindVaneBlockEntity.tick()` **на клиенте** → ветер Simple Clouds;
- **климат-датчик** (`ClimateSensorBlockEntity.reading`) считается **на сервере** через `sampleWorld()` → ветер ClimateSync (1.82 м/с);
- серверная механика тех же анемометра/флюгера (SU, обороты вала) — ветер ClimateSync.

Итог: три прибора — три разных числа.

### 2.2. Суточный ход и «тропичность» привязаны к ванильному биому

- Суточная амплитуда: `EarthPlatformBridge.diurnalDeltaC(celsius, dayTime, precipitation)` → `EarthTemperature.coldSweatDiurnal` с флагом `biome.hasPrecipitation()`: 0.28 MC (7 °C) для «дождевых» биомов, 0.45 MC (11.25 °C) для «сухих». В кубическом мире биом — это грубая климатическая зона Earth Platform; в логе `biomeCenterLevel=savanna`, а `biomeCenterUncached=plains` в одной и той же точке. Рядом лежащие блоки дают разницу ±2 °C только из-за биома.
- «Тропичность»: `SeasonBridge.isTropical` → `SeasonHelper.usesTropicalSeasons(biome)`; для `savanna` — `true`, поэтому сезонное смещение умножается на `tropicalScale = 0` и исчезает. Лиссабон (Csa/Csb по Кёппену) из-за биома `savanna` остался без зимы вообще.

Earth Platform при этом предоставляет собственную географическую модель сезона — `EarthWeatherProfile.of(lat, lon, elev, yearFraction, climate)` с амплитудой `(warmestQuarter − mean) · 1.15` и знаком по полушарию. ClimateSync её не использовал.

### 2.3. Cold Sweat: среднее по сетке 49 точек против точечного термометра

`ClimateSyncTempModifier.computeGrid` усредняет снимки по сетке Cold Sweat (7 × 7 точек с шагом 10 блоков, ±30 блоков). Внутри снимка есть члены Create: Atmospherics, зависящие от «вида на небо» (`canSeeSky`): смещение сезонного события (+2.0 °C, под кроной ×0.4), дождь и экстремальная погода (× `exposure`). Часть точек сетки оказывается под деревьями Earth Platform → среднее 25.97 °C, тогда как термометр в 3 блоках от игрока показывает 26.5 °C (точечное значение 26.53). HUD показывает `(int)` → **25**. Разница +0.56 °C — это не ошибка прибора, а усреднение чужих локальных членов.

### 2.4. Twistermill: мост не вызывался

`WindRotoBlockEntity.tickBearing()` (сервер) запрашивает ветер только если ротор **`Outside`** (не более `allowedBlocksAboveForOutside = 3` твёрдых блоков, включая листву, над ним) и не погружён в воду. Иначе `lastWindSpeed = 0` без обращения к провайдеру. Счётчики 0/0 означают, что за сессию ни один ротор на сервере до запроса ветра не дошёл: либо ротора в загруженных кубах не было, либо он «внутри» (например, под кроной деревьев Earth Platform). По логу различить это нельзя — в патче добавлена диагностика состояния ротора.

Отдельно: даже когда мост срабатывает, ClimateSync отдаёт Twistermill **приземный** ветер (1.82 м/с после `heightFactor = 0.35`), тогда как в обычном мире Twistermill получает базовый ветер региона Project Atmosphere без приземного профиля. Пересчёт Twistermill (`mph → 0.1 + 2.9·mph/65 → RPM`) при `atmosphereMaxRPM = 32` даёт для 1.82 м/с ≈ 8 RPM, а для базовых 5.19 м/с было бы ≈ 11 RPM. С анемометром рядом значение сходится (оба видят 1.8 м/с), но мельница крутится медленно.

### 2.5. Прогноз давления/влажности тоже синтетический

`pressureHpa=1004.9`, `humidity=0.512` — из `PressureGenerator` с нейтральным сидом и оценочной влажности по Кёппену/осадкам (`estimateHumidity`), облачность/осадки — локальная оценка ClimateSync (`precip=0.000 cloud=0.104`), которую никто не показывает: облака и дождь ведёт Simple Clouds. На геймплей не влияет, но эти числа в логе не стоит читать как «погоду».

---

## 3. Что изменено (патч, версия 1.0.1)

Файлы: `climatesync-sync-fix.patch` (исходники), `climatesync-1.0.1.jar` (собран в песочнице тем же ModDevGradle 2.0.152 / NeoForge 21.1.269, компилируется и собирается; **в игре не запускался** — нужна проверка на вашей сборке).

### 3.1. Клиент и сервер получают один ветер и одну температуру
- `WindsSimSimulationSampleMixin`, `WindsSimSimulationSampleWindToMixin`: на клиенте горизонтальный ветер и температура берутся из синхронизированного снимка (`ClientAtmosphereCache.fresh`, возраст ≤ 3 интервала синхронизации + TTL + 40 тиков). Пока снимок не пришёл или устарел — прежнее поведение (собственное значение AW).
- `WindsSimSimulationMixin`: замена `BiomeClimate.airC` и фиксация высоты на 64 работают и на клиенте по тому же снимку (база + суточный ход + сезон).
- Результат: анемометр, флюгер и климат-датчик показывают одно и то же; частицы/листва на клиенте двигаются с тем же ветром, что и мельница.

### 3.2. Климат из географии Earth Platform, а не из биома
- `temperature.diurnal.source = "earth_platform"` (по умолчанию): амплитуда суток — по климатической влажности колонки (`GeoClimateSample.typicalHumidity`), диапазон тот же, что у Earth Platform (0.28–0.45 MC). `"biome"` возвращает старое правило.
- `temperature.seasonCurve = "earth_platform"` (и `"auto"` теперь выбирает его): амплитуда сезона — `(CHELSA warmestQuarter − mean) · 1.15` (мин. 1.5 °C), фаза — по календарю Serene Seasons (начало весны = 1 марта), знак — по полушарию. Для Лиссабона это порядка ±5–6 °C вокруг 16.4 °C (оценка по CHELSA); Южное полушарие получает зимнее охлаждение летом Serene Seasons. `"cold_sweat"` и `"climatesync"` остаются.
- «Тропичность» для старых кривых теперь определяется по Кёппену колонки (классы 1–4) или широте, а не по биому.
- Кэш географии по ячейкам 32×32 (`EarthPlatformBridge.geoClimateCached`), чтобы горячий путь `BiomeClimate.airC` не пересчитывал климатические нормали на каждом запросе.

### 3.3. Cold Sweat согласован с термометром
- `cold_sweat.spatialSamples = 1` (по умолчанию): мировая температура Cold Sweat — снимок в позиции сущности. `49` возвращает сетку Cold Sweat.

### 3.4. Диагностика
- В строку `[ClimateSync] cubic diag` добавлены блоки `climate[diurnalSource, swingMc, seasonCurve, amplitudeC, yearFraction, tropicalGeo, koppen, humidity, warmestQuarterC]` и `twistermill[rotor=… outside=… submerged=… lastWindSpeed=… generatedRpm=… climateSyncWindMps=…]` — состояние ближайшего ротора Twistermill и тот ветер, который ClimateSync готов ему отдать.
- В `[ClimateSync][diag]` добавлены счётчики клиента `client[airCReplaced=… sampleWindReplaced=…]` — по ним видно, что клиент действительно перешёл на снимок сервера.

---

## 4. Как проверить после установки

1. Заменить `run/mods/climatesync-1.0.0.jar` на `climatesync-1.0.1.jar`, запустить, встать рядом с приборами и ротором Twistermill на открытом месте (не под кроной).
2. В новом `latest.log` найти `[ClimateSync] cubic diag` и проверить:
   - `client[airCReplaced=… sampleWindReplaced=…]` растут — клиент на снимке сервера;
   - `climate[swingMc=0.3…]` одинаков для `plains` и `savanna`, `seasonCurve=earth_platform`;
   - `atmosphericsDisplayed` и `coldSweatDisplayed` различаются не более чем на округление (0.5 °C);
   - `twistermill[rotor=… outside=true …]` и `twistermillCubicSamples>0` — мост работает; если `outside=false` — над ротором больше 3 твёрдых блоков (листва тоже считается), Twistermill сам не запрашивает ветер.
3. Сравнить показания анемометра, флюгера и климат-датчика: теперь они должны совпадать между собой и с `wind speed=` в диагностике.

---

## 5. Что остаётся на ваше решение

1. **Модель ветра.** `wind.provider = "project_atmosphere"` (по умолчанию) — географический преобладающий ветер, постоянный в течение дня (1.82 м/с у земли, западный → восток). `wind.provider = "climatesync_local"` — живое поле Create: Atmospherics (дрейф облаков Simple Clouds) с моделью рельефа ClimateSync: ветер меняется вместе с видимой погодой и совпадает с движением облаков. С пунктом 3.1 оба варианта согласованы между клиентом, сервером и Twistermill.
2. **Высотный профиль.** `surfaceFraction = 0.35` даёт слабый ветер у земли для всех потребителей, включая ротор Twistermill, который стоит на земле. Если мельница должна крутиться заметнее — поднимите `wind.profile.surfaceFraction` (например, до 0.5–0.6) или поставьте ротор выше.
3. **`seasonal.tropicalScale`** теперь действует только для кривых `cold_sweat`/`climatesync`; для `earth_platform` амплитуда уже географическая.
4. Синхронизация передаёт один снимок на игрока (ячейка 32×32 вокруг него). Приборы в пределах ~16 блоков от игрока получают точное значение, дальше — ближайшее.

---

## 6. Попутные наблюдения (не относятся к синхронизации)

- Earth Platform предупреждает: `Java ran short of its 8.0 GB of memory` (20:13:09) — на 8 ГБ кубический мир работает на пределе, возможны рывки при генерации.
- `Earth ores: twistermill:signal_quartz_ore_placed failed to place and was left out` — руда Twistermill не размещается в кубическом мире (генерация руд у Twistermill и так выключена в конфиге).
