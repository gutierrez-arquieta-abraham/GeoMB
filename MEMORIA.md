# GeoMB — Memoria del proyecto (consolidada)

> Contexto para retomar sin re-derivar. Consolida `MEMORIA_PROYECTO.md` (fundacional) + trabajo reciente.
> Última actualización: 2026-09-17. Cuando algo se marcó "pendiente" antes y ya se hizo, aquí manda lo reciente.

## Visión general
App Android (Java, package `com.memegrados.GeoMB`, Google Maps SDK). Cubre **Metrobús CDMX (L1–L7)**,
**Mexibús (Edomex, L1–L4 + ramales 1A/2A/3A)** y **Mexicable (L1/L2)**. Funciones: mapa de unidades en
tiempo real, buscador, líneas/estaciones, **planificador (A*)**, **recorrido con voz** (turn-by-turn),
afectaciones del servicio, reportes y notificaciones push (FCM).

## Convenciones / gotchas clave
- Ajustes en **Acerca de** (`AcercaFragment` + `fragment_acerca.xml`); persisten en `Modos` (SharedPreferences).
- **Numeración interna:** Metrobús 1–7; Mexibús 10X (ordinario), 11X (ramales 1A/2A/3A), 12X (exprés);
  Mexicable 20X. `baseLinea(n)`: ≥200→200+n%10; ≥100→100+n%10 (une ordinario/exprés/ramal de una troncal);
  else n. **`Servicios.base` mapea 111→101** (NO usar para distinguir ramales en transbordos; usar claveTerminal/mismoTrazo).
- **Prefijo `MXB `/`MXC `** se guarda en los datos (unicidad/matching) pero NO se muestra (`Planificador.sinMxb`);
  `Planificador.nombreMostrar(ctx,nombre,linea)` agrega el nº de línea si el nombre existe en varias ("1o de Mayo 2").
  La **voz** usa nombre limpio sin número (`nom()`).
- Terminología por sistemas: **transbordo** Metrobús↔Metrobús; **correspondencia** Mexibús/Mexicable entre sí;
  **conexión** entre Metrobús y Edomex (`palabraTransferencia`).
- minSdk ≥24 (usa `computeIfAbsent`/`removeIf`/`List.sort`). Cambios de app requieren recompilar.
- Seguridad: nunca tokens en claro (X Bearer, Firebase JSON): solo env vars / archivos seguros (chmod 600, solo EC2).

## Datos / assets
- `lineas.json` (Metrobús), `estaciones.json` (campo `icono`=drawable `ic_est_<l>_<n>`), `segmentos.json` (trazo por
  tramos), `sublineas.json` (couplets L7), `mexibus.json` (7 líneas Mexibús + exprés 12X + Mexicable 20X), `horarios.json`,
  `servicios_mexibus.json`.
- **Crashlytics (ene-2027):** plugin `com.google.firebase.crashlytics` 3.0.8 + `firebase-crashlytics` (BoM). Los cierres llegan solos; los errores que atrapa `Blindaje` se mandan como no fatales (`recordException`, clave `donde`). Debug y release reportan al mismo proyecto de Firebase (filtrar por versión en la consola). En release el plugin sube el mapping de R8.
- **SonarQube Cloud (ene-2027):** app → `.github/workflows/sonar.yml` + plugin `org.sonarqube` (`./gradlew sonar`, necesita el secreto `SONAR_TOKEN`; en sonarcloud.io apagar "Automatic Analysis" para GeoMB). Backend → análisis automático con `metrobus_app/.sonarcloud.properties`. Org `gutierrez-arquieta-abraham`.
- **Banner AdMob (`MainActivity.cargarBanner`):** arranca oculto y se muestra al cargar el primer anuncio; un refresco fallido ya NO lo oculta (antes parpadeaba y el mapa cambiaba de alto). Si la primera carga falla, reintenta a 1, 2, 4 y 5 min. `pause()`/`resume()` en onPause/onResume.
- **Idiomas (dic-2026):** curados = es, en, nah + fr, pt, de, it, ja, ko, zh-Hans (traducidos con IA al compilar; fuente en `tools/i18n/`, ver su LEEME). Android elige el idioma del teléfono solo; el selector (`Idiomas`) también. Los demás idiomas siguen con ML Kit (`Traductor`). `Idiomas.migrarACurados` (al arrancar) pasa a recursos a quien tenía fr/pt/… por ML Kit. **No se traducen** `voz_*` en ningún idioma, tampoco en inglés (decisión dic-2026: la voz del recorrido siempre es en español; no volver a agregarlas a `values-en`) ni lo que va a Metrobús/SITRAMYTEM: correos y PDF usan `Idiomas.espanol(ctx)`.
- **Borrar consulta (dic-2026):** botón `btn_borrar_od` (ícono `ic_reiniciar`) en el encabezado del planificador: `borrarConsulta()` quita la ruta (si hay recorrido en curso pide confirmar, porque lo detiene), vacía origen/destino y la última consulta guardada (`ult*Ruta`) y deja el panel expandido. `consultaGen` evita que un cálculo en curso dibuje su resultado después de borrar.
- **Vista de ruta (dic-2026):** con una ruta trazada se ocultan los íconos de estación de la red (la ruta trae los suyos; `crearEstacionesVisibles`/`crearMexibusVisibles` no crean más) y solo quedan las unidades a ≤150 m del trazo y, si reportan línea, de una línea de la ruta (`FiltroRuta`); la unidad seguida o buscada se queda siempre. Al quitar la ruta regresa todo.
- **Rendimiento (dic-2026):** medido con el código real (Robolectric, PC): datos de líneas ~10-100 ms, feed de 837 unidades ~4-17 ms, ubicar unidades en el trazo ~3-15 ms, primer Trazar ~0.5 s (armar el grafo; en gama baja varios s). Lo que trababa era el hilo principal y la espera del GPS. Cambios: el mapa se centra con la **última ubicación conocida** (≤10 min) y luego afina sin recentrar si el usuario ya movió el mapa; animación de unidades a **~30 cuadros/s** (antes 60) y **sin deslizar** con zoom < 13.5 o > 150 unidades en pantalla (`UnidadAnimador.setAnimar`); `distanciaEn` una vez por unidad y ciclo; al cambiar el zoom los íconos se repintan **por lotes de 24** (primero los del centro) y el caché de íconos solo guarda la escala actual; el grafo del planificador se arma en segundo plano (`Planificador.precalentar`) **2 s después de que las unidades ya están en el mapa** (al abrir la app competía por el procesador con la carga y el feed tardaba 2-3 s en interpretarse en gama baja); `calcular` va con candado (`CALCULO`), una búsqueda a la vez. Armar el grafo medía 10.7 s en el Xiaomi (debug): el bucle de transbordos compara ~1 millón de pares; ahora precalcula las paradas y descarta al instante los pares con Δlat > 800 m que no estén ambos en `CORRESP_MANUAL` (cota exacta de `Linea.distancia`). Mismo grafo (huella de aristas idéntica), ~3.4× más rápido en PC. Caché de hasta 3 grafos por (aeropuerto|Mexibús|cortes) (`GRAFOS`): alternar un viaje al AICM con uno normal, o el diagnóstico de un "no hay ruta", ya no reconstruye. El servicio AICM solo entra si el viaje toca una terminal del AICM (`esTerminalAicm`: "aicm" o "terminal 1/2"); antes cualquier nombre con "terminal" (p. ej. "MXB Terminal de Pasajeros", AIFA) lo metía. **Medidor** `Rendimiento` (hitos del arranque y última/peor/promedio por función; local, no se envía): Configuración → "Diagnóstico de rendimiento" → Copiar. El banco de tiempos (`BancoRendimientoTest`, con Robolectric temporal) no se versiona. **Medido en un Xiaomi (APK debug):** los trazos Mexibús congelaban ~12 s porque eran ~890 polylines (una por tramo entre estaciones y por color) → `TrazoServicios.unirContiguos` junta los tramos seguidos del mismo color (52); y el primer lote de carga ~15 s porque `aplicarMexibus` (2 veces por lote) volvía a fijar la visibilidad de cada polyline/marcador → ahora solo llama al mapa si cambia (`visTrazoMxb`, `EstMapa.visAplicada`). Los hilos de fondo (feed, datos) se veían lentos (~4 s, ~22 s) por el hilo principal saturado. Segunda medición (trazos 3.1 s Metrobús / 5.3 s Mexibús aún de golpe): los trazos ya no se agregan al mapa en el mismo cuadro: `encolarTrazo` los mete a una **cola** que agrega por cuadros con presupuesto de 12 ms (`procesarColaTrazos`), y `encolarAccion` corre lo que va después (aplicarSeleccionLinea, banderas `trazosMbListos/MxbListos`, hitos) cuando todo lo anterior ya se agregó. Si hay ruta trazada (`redAtenuada`), los trazos pendientes se agregan ya atenuados. En Diagnóstico: "Mapa: preparar trazos …" (cálculo) y "Mapa: trazos (por cuadro)" (lo que congela cada cuadro).
- `RutasMixtas.java`: secuencias exactas de servicios/couplets (L4, L7, A31, C2, C3, C21, H72; `rutaL4()` da Ruta Norte/Sur).
  - **Línea dueña de cada mixta** (`RutasMixtas.lineaDuena`, decisión del usuario): **A31 = L1; C2, C3, C21 = L2; H72 = L7**. Aunque pase por estaciones de otra línea es la misma unidad de su línea: la ficha de estación (app `ServiciosEstacion.colorRuta` y web `servicios_estaciones.json`) pinta esa ruta con el color de su línea; en el planificador el tramo mixto que cruza de línea lleva color y etiqueta "Línea N" de la dueña (`Paso.lineaServicio`, JSON "ls") y la voz al abordar dice ", unidad de Línea N" (`Parada.lineaServicio`). La lógica (transbordos, terminales) sigue usando `linea` de la estación; el cambio de línea dentro de la misma unidad NO se anuncia como transbordo (`tipoCambio`).

## Mexibús (capa aparte, bajo toggle "Mostrar Mexibús")
- `GtfsRepository.getMexibus()` / `getRuteables()` (= Metrobús + Mexibús **solo si el ajuste está activo**);
  el caché del grafo se invalida con `grafoMexibus`. Mapa: `MapFragment.dibujarMexibus()`/`aplicarMexibus()` (onResume).
- Líneas: 101 L1 #009D57 (Cd. Azteca↔Ojo de Agua), 102 L2 #E4022D, 103 L3 #0BA9CC (trazo **híbrido**, ver abajo),
  104 L4 #F8971B (Indios Verdes↔U. Mexiquense/UMB), ramales 111 L1A (Ojo de Agua↔AIFA/Terminal Pasajeros),
  112 L2A (circuito que sale y vuelve a **Las Américas**, retorno en Río de los Remedios; **Libertadores de América NO es terminal**, es la última antes de volver), 113 L3A (Acuitlapilco↔CEDA Chicoloapan, circuito).
- **Correspondencias por cercanía** ≤ `RADIO_CORRESP=800 m` (ya no por igualdad de nombre; el prefijo MXB evita homónimos).
  Reales >800 m en `CORRESP_MANUAL` (Las Américas L1↔L2/L2A ~1 km). Cruces Metrobús↔Mexibús: Indios Verdes (L4↔MB L1/L7),
  Pantitlán y Calle 6 (L3↔MB L4), Río de los Remedios (L2A↔MB L5, 105 m). Nombres con "(conexión Metrobús Lx)" en los datos.
- **Espera por frecuencia** (`esperaExtra`): Metrobús 0; troncales Mexibús +120 s; ramales +420 s; exprés +240 s; Mexicable +60 s.
- **L3 híbrida:** el KML de L3 tiene desfase (~9 estaciones seguidas lejos del LineString). Se usa geometría del KML donde
  cubre ambas estaciones del tramo y **recta** en el tramo divergente (todas las estaciones caen sobre la línea).

## Mexicable (MXC)
- 201 L1 rosa #C2185B (Santa Clara↔La Cañada, 7 est), 202 L2 verde #62AF44 (Indios Verdes↔Hank González II, 7 est).
  Trazo sólido. Conexiones por cercanía (Santa Clara↔Mexibús L4, Hank González L1↔L2, Indios Verdes↔MB L1/L7 + Mexibús L4,
  Periférico↔Mexibús L4). L3 del Mexicable pendiente (en obra). Jingle recortado `res/raw/tururu.mp3`.

## Servicios finos de Mexibús + exprés — `assets/servicios_mexibus.json` + `ServiciosMexibus.java`
- **Rosa y Mixto son PREFIJOS** (no patrones de parada); el patrón real es Ordinario o Express.
- Exprés = líneas 12X (121 L1, 122 L2, 123 L3, 124 L4), moradas/punteadas en el mapa; paradas = las marcadas "Servicio Exprés".
- **Servicios con lista de paradas propia (se RUTEAN como variante):** L1 **TR3/TR4**, L3 **Express 1/2/3/Express Rosa**.
  (TR1 = L1 ordinario = línea 101 completa.) L4 exprés (124) ya trae solo las 13 paradas express (UMB↔La Raza) con manejo
  especial del couplet (La Raza "únicamente descenso", Indios Verdes) → NO se toca. L2 exprés: patrón de paradas **pendiente**.
- **Ruteo por variante** (`Planificador.agregarVariantes()`): cada exprés real es una **subsecuencia de la línea 12X**; se
  omite la exprés genérica de L1/L3 y se agregan las variantes como rutas por secuencia (geometría de la 12X). La voz nombra
  la variante (`ServiciosMexibus.codigoPorTramo`/`codigoUnico`).
- **Ruteo por KILOMETRAJE:** arista intra-línea `dist/6 m/s + 20 s` (no nº de paradas); correspondencias ≤800 m suman
  caminata (`dist/1.4 s`).

## Planificador — `Planificador.java` / `PlanificadorFragment.java`
- Grafo cacheado (líneas dirigidas + mixtas + variantes exprés) + A* (heurístico: distancia en línea recta al destino más
  cercano / VEL_MS, misma fórmula que `costoTramo` → admisible y consistente por construcción, misma ruta óptima que Dijkstra
  pero explorando menos nodos) con preferencia de servicio (svcPref) y cortes por afectación. `Ruta` = pasos + instrucciones +
  trazo + secuencia. Trazo por paso vía `geomSentido`→`subRuta`; respaldo a rectas.
- **panel_resultado:** SOLO indicaciones en texto (una por tramo: "{línea/servicio} → {terminal} · N estaciones") + filas de
  transferencia. Se itera `pasos`/`instrucciones` (1:1; `mismoTrazo` une ordinario↔exprés, ramales sí son trazo distinto).
  **Ya NO lista estaciones.**
- **panel_estaciones (deslizador):** estaciones con **pictograma** (`Iconos.pictograma`, respeta nuevo/antiguo, respaldo a punto
  de color) + chips de instrucción por tramo ("Aborda/Toma · dirección {terminal}") + centrado/resaltado de la estación actual.
- **panel_zoom_ruta** acotado por arriba para no cubrir las tarjetas superiores.

## Recorrido con voz — `RecorridoService.java`
- Foreground service; ubicación continua (~1 s / mín 0.5 s). Sigue en segundo plano al cerrar (`onTaskRemoved`). Puntero pegado
  al trazo (snap) + brújula propia (`ic_compass`).
- Voz **Mia** (AWS Polly) guardada en almacenamiento externo propio de la app `Android/data/<paquete>/files/voz/` (NO caché: el
  sistema podía borrarla bajo presión de espacio; accesible con un explorador de archivos, sin permisos especiales; cae a
  `getFilesDir()/voz/` si no hay externo disponible; carpetas: ver "Caché de voz" abajo), endpoint
  `/api/tts?voz=Mia&texto=`, timeout ~4 s → respaldo TTS Android (connect 3 s/read 8 s). **Tururu 70%**; jingle `tururu_mxb`(≥100)
  /`tururu_mb`, elegido por la **línea que VAS VIAJANDO** (`seq.get(best).linea`), no la de la próxima parada.
  `tururu_mxb.mp3` = el aviso REAL de una unidad de Mexibús (arpegio Sol–Si–Re–Sol,
  784/988/1175/1568 Hz, 3.3 s), sacado de una grabación del usuario (dic 2026): recortado justo antes de la voz,
  pasa-altas 500 Hz (quita el motor), reducción de ruido, estéreo 44.1 kHz, −16 LUFS como la voz. `tururu.mp3` es de Metrobús: NO tocarlo.
  **Mexicable (≥200) conserva el jingle anterior** en `tururu_mxc.mp3` (`RecorridoService`: ≥200 mxc, ≥100 mxb, resto mb).
- **Rutas por estación (Metrobús):** `Horarios.quePasanPor`/`tramoEnLinea` usan primero `Horarios.paradasExactas` = la secuencia real de `RutasMixtas.SECUENCIAS` (`RutasMixtas.paradasDe`, filtra por variante: Ruta Norte ≠ Ruta Sur) y solo sin secuencia el rango entre extremos. El rango fallaba en L4 (lazo), L7 (catálogo con 2 sentidos) y mixtas (A31 entraba por el "cruce más cercano": sin San Simón, con Tolnáhuac/Circuito de L3). A31 para hasta **San Simón** (L1), **NO** en Manuel González, y entra a L3 en Tlatelolco. `aliasEst` expande Dr./Sta./Gral. Mapa (`seleccionarServicioCiti`) y `CitiListaFragment` también usan las paradas exactas.
- **Mapa: carga progresiva** (`MapFragment.cargarLote`/`programarCarga`): al llegar la red se dibujan solo los trazos; estaciones Metrobús, luego Mexibús/Mexicable y luego unidades se crean por lotes de `LOTE_MARCADORES` (18) cada `PASO_CARGA_MS` (48 ms), primero las más cercanas al centro de la cámara. Mexibús se dibuja 3 pasos después que Metrobús. `onCameraIdle`, el refresco de unidades y centrar-en-cercana pasan por ahí. No volver a crear todos los marcadores en un mismo cuadro (congelaba/ANR).
- **Radios (Haversine), valores actuales:** `CERCA_M=50`/`PASO_M=100` (Metrobús) y `CERCA_MXB_M=50`/`PASO_MXB_M=100` (Mexibús),
  `COBERTURA_EXTRA_M=50`, `CAMBIO_LINEA_M=15`, `FIN_M=30`; Indios Verdes usa ZONA (corredor de andén `ZONA_CERCA_M=70`) y andenes
  largos `ANDEN_LARGO_M=55`. (Los valores viejos 60/20 y 500/80 quedaron obsoletos.)
- **Techos de Metrobús L1/L2/L3/L5/L6** (`AndenesMetrobus`, generado con `java_mb.py` desde las mediciones satelitales +
  historial Esri Wayback, dic-2026; hojas en `docs/techos_metrobus/`): mismo formato y mismo mecanismo que `AndenesMxb`
  (lado 1 = ida de lineas.json, 2 = vuelta; central = ambos). `estacionMetrobus` toma la estación cuyo techo esté a
  ≤35 m del punto de la parada (`MAX_PUNTO_A_TECHO_MB_M`); si no, radio de siempre (Indios Verdes, San Lázaro L5 y las
  estaciones de un solo sentido que solo están en estaciones.json). La llegada cuenta de techo a techo de TODA la estación
  (ambos sentidos y el hueco entre plataformas) +30 m por punta (`distanciaTechoACorredor`), igual que en Mexibús.
  Félix Cuevas y Hamburgo L1 separan andenes por servicio: por ahora ambos techos cuentan para los dos sentidos.
- **Andenes de Mexibús por sentido y servicio** (`AndenesMxb`, generado; dic-2026, medidos a ojo sobre satélite): cada estación
  (salvo Indios Verdes y CEDA, que tienen su mecanismo) trae corredores de andén por sentido A/B (A = trazo `ruta`) y por servicio
  (ordinario/exprés). `Planificador.ladoMxb` saca el sentido de la estación vecina al armar la secuencia (`Parada.ladoMxb`) y
  `distanciaAndenMxb` mide contra el corredor de ese sentido/servicio con `RADIO_ANDEN_MXB_M=40` (prioridad sobre andén largo y
  Clínica 93/76). Reglas del usuario: L1 dos techos = adelante exprés, atrás ordinario (Insurgentes/Hidalgo: un techo por sentido,
  hacia Ojo de Agua el sur); L4 escalonada = hacia UMB el 2.º techo; L3 dos plataformas = una bahía por sentido (Barquito O, Riva
  Palacio E, Neza E, López Mateos O, Palacio O→Pantitlán / E→Chimalhuacán, Villada E, Rayito N); L3 Las Flores–Refugio = de punta a
  punta. Centro Cultural L2A: el trazo pasa antes por la calle del norte (~9-14 m, sentido contrario); con rumbo GPS decide el sentido de avance (`Planificador.fueraPorLimiteLateral`: a contraflujo no cuenta, a favor tolera 25 m); sin rumbo, `limIzq` 8 m.
- **Correspondencias de ramales:** `Locuciones.correspManuales` quita la propia línea con `claveTerminal` (no `baseLinea`): Las Américas L2A anuncia L1 y L2; Ojo de Agua L1A anuncia L1; Acuitlapilco L3A anuncia L3. Generador y hojas en el scratchpad de la sesión.
- **L5 con calzadas separadas por sentido** (`CentradoSentidos`, lo aplica `GtfsRepository.cargarLineas` sobre
  `estaciones.json` con `L5-ida`/`L5-vuelta` de `sublineas.json`): si los dos carriles quedan a ≥15 m entre sí frente a la
  estación (y ella a ≤80 m de ambos; terminales no), la estación se mueve al PUNTO MEDIO de los dos carriles (mapa,
  planificador y recorrido) y su radio (`radioCerca`/`radioLlegada`/`radioCruce`) crece lo que se movió. Hoy: 15 estaciones
  (5 de Mayo +28 m, El Coyol +21, Preparatoria 3 +22, Oriente 101 +14, Metro Coyuya … Ganaderos +7–15 m). También las que
  quedaron a ≥15 m a un lado de un trazo compartido (Talismán +31 m, 314 Memorial +60 m): se llevan al trazo.
- **Avisos:** abordaje inicial "Aborda una unidad con destino a {terminal}, servicio {X}[, unidad rosa]. {N} estaciones";
  conexión "Camina hasta la conexión con {estación} {línea}" + "Toma el autobús con dirección {terminal}"; transbordo/
  correspondencia "Baja y realiza tu {palabra}" + dirección; unidad (ordinario↔exprés) "Baja y toma el servicio {X} con dirección a {terminal}".
- **Dirección/terminal** (`direccionTerminal` en la voz, `Planificador` en pantalla), dic 2026: Metrobús salvo L4 → la terminal del
  **SERVICIO** que te lleva sin bajarte y termina más cerca de donde bajas (`Horarios.terminalServicio`: rutas no mixtas de
  horarios.json que cubren a→b, prefiere las que circulan ahora). Deportivo→Hamburgo = "Insurgentes"; Chilpancingo→Circuito =
  "Indios Verdes" (Buenavista–El Caminero no llega). Mixtas (A31…) → terminal de su ruta (`terminalesTramo`). Sin servicio que
  cubra → lo de antes (terminal canónica L2/L6/L7, extremo de la línea en 1/3/5/6, planificador en couplets). Mexibús/otros →
  `terminalSentido`. Salvaguarda: la dirección NUNCA es la estación donde vas. Alias: IPN→"Instituto Politécnico Nacional",
  "Dep. 18 de marzo"→"Dep. 18 Mzo". Prueba: `HorariosTerminalServicioTest`.
- **Servicio Mexibús automático** (dic 2026): ya NO se pregunta Ordinario/Exprés (mapa y CITI). `MapFragment.mejorServicioMexibus`
  prueba las combinaciones por troncal con exprés (máx. 3) y elige la de menos unidades (`instrucciones`) y, a empate, menos
  minutos. **L4 en la voz:** al abordar o transbordar a L4 se dice ", servicio Ruta Norte/Sur" (`rutaL4Tramo`, por la primera parada
  exclusiva de una ruta; nada si todo el tramo es compartido).
- **Indios Verdes:** andenes co-ubicados con nombres distintos por sistema. La "próxima" **salta andenes co-ubicados** (mismo
  núcleo + <350 m, `coUbicada`) para no repetir "próxima Indios Verdes" ni pisar el aviso de conexión.
- **Puente de Fierro:** la llegada considera además el **acceso peatonal** (19.602869, −99.033683), usando el mínimo entre andén y acceso.
- L4 nombra su **ruta** en la voz (Norte/Sur/L4 en tramo compartido). Descarga de audios offline (`DescargaVoz`/`Locuciones`): base + correspondencia/terminal; por línea/todas/borrar.
- **Caché de voz (esquema 2, `Fragmento.rutaRelativa` + `CacheVoz`):** `voz/<voz>/_generales/<hash>.mp3` (conectores, tips,
  "N estaciones", avisos sin estación) y `voz/<voz>/<Metrobus|Mexibus|Mexicable>/<L1|L1A|...>/<estación>/<hash>.mp3` (todo lo de la
  estación, incluido su nombre; el exprés comparte carpeta con su troncal, el ramal tiene la suya). `hash = Integer.toHexString(texto.hashCode())`.
  `CacheVoz.existente()` revisa antes de pedir al servidor: mueve lo del esquema anterior (`_comunes/`, `_estaciones/`, `<línea>/_general/`,
  ramales en la carpeta del troncal) y copia la misma estación desde otra línea/sistema. `DescargaVoz` pide cada frase una sola vez
  y la copia a las demás carpetas. Exportar/importar `.zip` (`VozZip`) con esa misma jerarquía; un zip del esquema anterior también sirve.
  Corrección de pronunciación: una sola copia, `Locuciones.nom()` (la usan recorrido y predescarga).
- **Lógica de voz ÚNICA en `Locuciones`** (antes `Locuciones` era una réplica aislada de `RecorridoService` y se desincronizaba):
  `nom()`, `lineasEnEstacion()` (Haversine ≤600 m + `EXCL_CORRESP` + `corrManualLineas()`), `basesCorresp()`, `transferenciaTexto()`,
  `vozTerminal()`, `etiquetaLinea()`, `nombreConexion()`, `esTerminal()`, `palabraTransferencia()`, `vozTxt()` (variantes `_ximena`).
  `RecorridoService` solo tiene envoltorios que reciben la `Parada` y delegan; `DescargaVoz` llama lo mismo, así el texto (y su hash
  de audio) es idéntico en vivo y en la predescarga. La predescarga ya no baja los avisos simples completos ("Llegando a estación: X"):
  en vivo van en pedazos (conector en `_generales` + nombre en la carpeta de la estación).

### Progreso y bitácora persistentes — `RecorridoService`
- Mientras dura el viaje se guarda en disco (prefs `recorrido_estado`): `ruta` (secuencia), `base` (Ruta completa vía
  `Planificador.rutaAJson`, para redibujar el mapa), `prog` (avanceMin, actualIdx, ultLlegando/ultProxima = avisos ya dados,
  terminalesTramo y la BITÁCORA: tramos con servicio real, estación inicial y final). Se borra al llegar o al detener.
- Si el SO mata la app, el servicio (START_STICKY) lo restaura y NO reinicia los avisos: sigue donde iba sin repetir
  correspondencias/conexiones/transbordos ya hechos. El mapa redibuja `rutaBase` (MapFragment.retrazarSiRecorridoRuta).
- Verificado con simulación Bosques del Valle → IPN cortada al 55 % (Cerro Gordo, ya pasado Puente de Fierro).

### Unidad equivocada (ordinario ↔ exprés de Mexibús) — `RecorridoService.detectarServicioEquivocado`
- Tramo ordinario (101–104) y la unidad pasa DE LARGO (siempre ≥3 m/s) dos estaciones seguidas que el exprés no atiende → va en exprés.
  Tramo exprés (121–124) y la unidad SE DETIENE (≥8 s a <1.5 m/s) en dos de esas estaciones → va en ordinario. Entre una y otra
  debe verse ≥6 m/s (a bordo, no caminando).
- Al detectarlo: voz `voz_servicio_equivocado` y se recalcula con el Planificador desde la siguiente estación del servicio real
  hasta el destino y se UNE de inicio a fin con lo ya recorrido (`Planificador.unirConRecorrido`): tramos previos tal cual, el
  tramo actual con el servicio real desde donde se abordó, y lo recalculado. El mapa dibuja esa bitácora completa. Necesita
  `RecorridoService.rutaBase` (lo ponen MapFragment y CitiTrayectoFragment al iniciar); sin ella queda solo lo recalculado.
  hasta el destino (`aplicarRutaRecalculada`, sin detener el servicio). El mapa la redibuja vía `RecorridoService.rutaRecalculada`.
- Segunda señal (líneas con pocas estaciones saltadas): tiempo a bordo vs distancia contra el modelo del planificador
  (6 m/s + 35 s por estación donde para cada servicio), desde 1.5 km a bordo. Si apunta al otro servicio, basta UNA estación
  en vez de dos. Sola no decide (el tráfico pesa más).
- Verificado con simulación Bosques del Valle / Coacalco Tultepec → Ecatepec (8 casos: ambos sentidos detectan, los correctos no;
  en el tramo corto la señal de tiempo adelanta el aviso a la primera estación saltada).

### Volumen de los avisos — `RecorridoService`
- Volumen = solo el volumen MULTIMEDIA del teléfono (reproductor al 100 %). Hubo un control "Volumen de los avisos" en
  Configuración solo para diagnosticar (Xiaomi); se QUITÓ a pedido del usuario. Los botones de volumen controlan el
  multimedia dentro de la app (`setVolumeControlStream(STREAM_MUSIC)` en MainActivity/CitiActivity). **Ximena** va además
  a −4 dB (`RecorridoService.RECORTE_XIMENA` = 0.63): mide igual (−16 LUFS) pero se percibe más fuerte.
  **Atributos de audio:** la voz se reproduce SIN `setAudioAttributes` (igual que el jingle de `MediaPlayer.create`) y el
  **foco de audio** se pide como `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE` + `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` (como Maps).
  Se probó pedirlo como `USAGE_MEDIA` y Spotify/el sistema dejaron de bajar la música durante el aviso: NO volver a eso.
  Los atributos del foco no cambian el volumen de la voz (eso lo resuelve VozPcm, abajo).
  **Voz → WAV estéreo 44.1 kHz con el volumen YA APLICADO en las muestras** (`VozPcm.wav(ctx, fuente, ganancia)`,
  `RecorridoService.reproducirDescargado`, caché `cacheDir/voz_pcm`, reproductor al 100 %). Diagnóstico en Xiaomi
  (diagnóstico temporal en Configuración, ya retirado): solo el jingle (estéreo 44.1 kHz) respetaba `MediaPlayer.setVolume`; toda la voz
  (mono 22–24 kHz: mp3, su WAV y la voz del teléfono) sonaba fuerte aun con ganancia 0.0025. Aplica también a la voz del
  teléfono (TTS → archivo → VozPcm). Si la conversión falla (o tarda >5 s) se reproduce el original con ganancia en el reproductor. TODO viene al MISMO nivel, −16 LUFS: el servidor sirve la voz normalizada (`tts_backend._normalizar`,
  `<clave>.n1.mp3`, hecha desde el crudo sin re-sintetizar) y los jingles `res/raw/tururu*.mp3` se normalizaron igual.
  Antes cada motor venía a su nivel (Ximena ~−13, Mia ~−22) y había que mover el volumen entre avisos. Caché del
  teléfono en `voz_n1/` (`CacheVoz.CARPETA`; `limpiarVersionesViejas` borra `voz/`). Sin `LoudnessEnhancer` ni
  atenuaciones de la app. Arranque suave ~150 ms (`subirSuave`) y espera al vaciado del búfer (`colaSalidaMs`).
  Medir: `ffmpeg -i x.mp3 -af apad=whole_dur=3,ebur128 -f null -`.
- El TTS de respaldo se GRABA a wav (`synthesizeToFile`, `hablar`/`ttsGrabado`) y se reproduce con `reproducir()` para que
  le aplique la ganancia: el motor de Xiaomi ignora `KEY_PARAM_VOLUME` (si la grabación falla, cae a `speak()` directo).
- **Fragmentos (dic 2026):** en **todas las líneas y con las dos voces** (`Locuciones.avisosEnFragmentos` = true) los avisos de terminal/correspondencia/bajada
  también van en pedazos: conector (`voz_term_prox_prefijo`/`voz_proxima_prefijo`/…) + nombre de estación + transferencia
  compartida (`Locuciones.tfFragmento`: "Correspondencia con Línea cuatro") + instrucción (`instruccionBajadaFragmentos`;
  conexión = "Camina hasta llegar a la conexión con" + estación + etiqueta) + última estación. `DescargaVoz.textosLinea`
  genera los MISMOS pedazos y `limpiarFrasesViejas` borra las frases completas viejas de las carpetas de estación de la voz
  descargada. **Ximena** usa sus conectores propios (`Locuciones.prefijoProxima/prefijoLlegada`: "Próxima estación…
  terminal", "Llegando a…") y su transferencia "… transbordo con…" (sin los "…" iniciales vía `tfFragmento`).
- Números de línea en la voz con palabras (`Locuciones.numHablado`, `R.array.voz_numeros`): Fish se comía el dígito final.
- **Accesibilidad (dic-2026):**
  - Llegada en Mexibús **de punta a punta del techo**: `Planificador.distanciaTechoMxb` solo cuenta si la proyección cae
    entre las puntas del andén de tu sentido/servicio (AndenesMxb), con `RADIO_TECHO_MXB_M` = 20 m de margen lateral
    (`RecorridoService.llegaste`, también para el fin). Próxima/cruce/correspondencias siguen con `distanciaAndenMxb` + 40 m.
    Metrobús sin cambios (círculo de 50 m; sus techos no están medidos).
  - "Faltan unos 500 / 200 metros para llegar a X. Ahí bajas / Es tu destino" hacia la estación donde bajas
    (`DIST_AVISO_M`, `esBajada`); solo si al anunciar la próxima faltaba > umbral + 100 m.
  - Orientación a pie al llegar a un cambio de LÍNEA (`guiaCaminar`): "el andén de {línea} está a unos N metros hacia el
    frente/atrás/la derecha/la izquierda, según el avance de la unidad" (rumbo de la parada anterior a la actual contra el
    rumbo al otro andén; `Planificador.centroAndenMxb` en Mexibús). Se omite a < 25 m.
  - Lado de las puertas: NO se avisa (los andenes de AndenesMxb están sobre el trazo; no dicen de qué lado queda el techo).
  - Subtítulos: el texto de cada aviso de voz (`registrarSubtitulo`, `Locuciones.paraMostrar` deshace "Meksibús" etc.) se
    muestra 60 s en la notificación del recorrido (texto colapsado + `nr_aviso` en la expandida).

## Afectaciones + notificaciones (evitar duplicados)
- **Avisos de GeoMB desde Instagram (ene-2027):** push `tipo: "aviso_geomb"` (tema `actualizaciones`, canal
  `avisos_geomb`, notificación con imagen grande) → `AvisosGeoMB.guardarPendiente`; al abrir `MainActivity`/`CitiActivity`
  (`onResume`, si no hay bloqueo ni actualización obligatoria) `AvisosGeoMB.revisar` muestra UNA vez la ventana emergente
  (título, imagen de `/data/imagen_aviso/…`, texto; traducidos con `Traductor`). Sin push, la toma de
  `/data/avisos_geomb.json` (vigentes). Vistos en `geomb_avisos/vistos`. Servidor: `avisos_instagram.py` (metrobus_app).
- **EC2 push** → `MensajesService.notificarAfectacion` (topic `afectaciones`), autoritativo cuando el EC2 vive.
- **Local Metrobús** → `ManifestacionesService` (WebView scraping incidentesmovilidad.cdmx). **Local Mexibús** → `AfectMexibusFeed`
  (port a Java del parser de `mexibus_afectaciones.py`, lee los MISMOS 3 RSS). Ambos solo cuando EC2 caído.
- **BUG resuelto:** `ec2Activo()` descargaba en el **hilo principal** (notificar() corre en el UI thread por el callback del
  WebView) → `NetworkOnMainThreadException` → SIEMPRE false → el local notificaba SIEMPRE junto al push → **2 notificaciones**.
  **Fix:** liveness en **segundo plano** (`refrescarEc2()` en executor, cada ciclo); `ec2Activo()` lee solo cache; asume "vivo" hasta
  lectura confiable; caído tras epoch >240 s o 3 fallos seguidos.
- IDs unificados push ↔ AfectMexibusFeed: `4510 + hash(linea|lugar)`. Etiqueta `etiquetaLineaNotif`; ícono `Tipografia.bitmapLineaLogo`.
  Panel de estado alimentado por `AfectacionesMexibus` (JSON EC2) / local; bloqueo de ruteo por sin servicio / circuito / paso de largo.
  **Nota:** `AfectacionesMexibus` NO filtra por rango de línea → el mismo JSON (`/data/afectaciones_mexibus.json`, ahora fusión de Mexibús + Metrobús +
  manuales, ver Backend) alimenta el panel de **ambos** sistemas y **persiste** (ya no depende de cachar el push FCM).
- **Ruteo Metrobús con el panel (respaldo, ene-2027):** el bloqueo por estación/sentido de Metrobús lo decide
  `ManifestacionesService` (lectura local); si esa lectura falla en el teléfono, antes la tarjeta se veía pero el planificador
  la ignoraba (caso real: L5 Recreo, «Obstrucción de carril» + «Sin servicio en dirección a Preparatoria 1», te bajaba ahí
  viniendo del norte). Ahora `AfectacionesMexibus` también toma de las filas 1–7 del panel SOLO el caso inequívoco
  (`ManifestacionesService.estacionesSentidoMetrobus`: cierre u obstrucción de carril + sentido explícito + estaciones con
  nombre exacto; nada con retraso, «ambos sentidos», rangos «A - B» ni «línea completa») → `Manifestaciones.porSentidoPanel`,
  que consultan `bloqueadoHacia`/`sentidosBloqueados`. El planificador ya sabe seguir a la siguiente estación y regresar
  (transbordo al sentido contrario de la misma línea). Test: `AfectacionesMexibusSentidoMetrobusTest`.
- **Interruptor de la lectura local (ene-2027):** en el modo personalizado, **oculto hasta escribir la frase
  `Modos.FRASE_LECTURA_METROBUS` = «Estado del servicio en el teléfono»** (igual que «Feed en el teléfono» para el
  GTFS-rt local), «Lectura local de Metrobús en este teléfono» (`sw_lectura_local`). Al salir del modo personalizado
  vuelve a encenderse. Guardado en `geomb_lectura_local/activa`, **encendido por defecto**.
  Apagado: `ManifestacionesService.iniciar()` no arranca, el servicio se detiene y se borran sus bloqueos/cortes/tarjetas;
  el ruteo queda con lo del servidor (incl. el respaldo de cierres por sentido). Ojo: apagado tampoco hay respaldo local de
  avisos Metrobús/Mexibús si el servidor se cae. El panel muestra si la última lectura trajo la tabla (`ultimaLecturaOk`)
  o falló (`ultimaLecturaFallida`).

### Tocar una notificación abre su módulo — `DestinoNotif.java` (dic 2026)
Todas las notificaciones arman su PendingIntent con `DestinoNotif` (extra `destino_notif`); `MainActivity.irADestino()` y
`CitiActivity.irADestino()` lo leen (y lo consumen) en `onCreate`/`onNewIntent`:
- Afectación (FCM, monitor Metrobús, feed Mexibús) → Servicio › Llegadas con la tarjeta de ESA línea desplegada y la vista en la tabla de estado.
- Elevadores/mantenimiento/otras → Llegadas con la vista en el panel inferior.
- Aviso de llegada (`LlegadaService`) → Llegadas con línea y estación ya elegidas (Metrobús 1–7); en CITI, `CitiTiemposFragment` de esa estación.
- Seguimiento de unidad / alerta de distancia → mapa siguiendo esa unidad; resumen y `AlertasUnidadesService` → Mis unidades.
- Descarga de audios → Configuración. Sincronización → mapa. Recorrido y velocidad: igual que antes (`EXTRA_ABRIR_RUTA`, reporte).
**Gotcha:** el requestCode sale del destino + datos. Antes todas usaban 0 hacia MainActivity y, con `FLAG_UPDATE_CURRENT`,
eran el MISMO PendingIntent: los extras de la última notificación pisaban los de las demás.

## Horarios especiales del panel — `HorariosTemporales.java` (ene-2027)
Los horarios de fin de año / festivos que Mexibús, Mexicable o Metrobús publican SOLO en la imagen del aviso los lee la
IA en el servidor (`horarios_aviso.py`) y el admin los aprueba en `:8443/admin/horarios`. La app baja
`/data/horarios_temporales.json` (con cada refresco de afectaciones, máx. cada 10 min; guardado en preferencias) y
`Horarios.ventanasHoy` le pone encima el horario especial ESE día a las rutas de esa línea cuya terminal casa (salida
desde el origen = ida, desde el destino = regreso; terminal vacía = ambos sentidos, p. ej. Mexicable). Las demás rutas
siguen con `assets/horarios.json`. Si cambian los nombres de terminales en `horarios.json`, regenerar
`data/horarios_terminales.json` en el backend. Test: `HorariosTemporalesTest`.

## Backend / servidor (`https://geomb.duckdns.org`: Oracle Cloud desde ene-2027; EC2 Ubuntu 78.14.99.249 de respaldo)
> Migración e instalación en Oracle: `metrobus_app/docs/SESION_2027-01_oracle.md`. Donde abajo dice "EC2", aplica igual al servidor de Oracle.
Repo backend: **github.com/gutierrez-arquieta-abraham/metrobus_app** (rama `master`). nginx (Certbot/Let's Encrypt) al frente;
gunicorn en `127.0.0.1:8000`. Firebase service-account (`/home/ubuntu/firebase.json`) y llaves solo en EC2 (nunca al repo/chat).
**Layout real y servicios systemd:**
- **`metrobus-web.service`** → `app.py` (Flask, `gunicorn app:app`) en `/home/ubuntu/metrobus_app`, env `/home/ubuntu/geomb.env`
  (+ drop-in `kyc.conf` con llaves Didit). Sirve web + `/data/*` + blueprints `didit_backend` (KYC), `tts_backend` (Polly), `admin_afect`.
- **`metrobus-push.service`** → `push_metrobus.py` en `/home/ubuntu` (raspa estado Metrobús del gov + elevadores/mantenimiento → FCM).
- **`mexibus-afectaciones.service`** → `mexibus_afectaciones.py` en `/opt/geomb-afect` (3 feeds RSS.app → FCM + panel Mexibús). poll=60 s.
- Deploy: `deploy_backend.sh` (scp desde la PC a las 3 rutas + reinicia los 3 servicios). `.env`: comentarios en su propia línea (systemd no los ignora).
  El **venv** (`/home/ubuntu/venv`) ya trae todas las deps → NO usar pip del sistema (PEP 668 lo bloquea). `requirements.txt` completo
  (Flask, requests, gtfs-realtime-bindings, firebase-admin, beautifulsoup4, boto3).

**Panel de afectaciones (fusión al vuelo):** `app.py` sirve `/data/afectaciones_mexibus.json` **calculado en cada request** (no archivo estático),
mezclando 3 fuentes por línea: feed Mexibús (`AFECT_MXB_OUT` = `data/afectaciones_mexibus.json`, lo escribe `mexibus_afectaciones.py`) +
estado Metrobús (`data/afect_metrobus.json`, lo escribe `push_metrobus._escribir_estado_metrobus`) + **overrides manuales** (`data/afect_manual.json`).
El manual **gana** mientras no venza; si una línea trae varias afectaciones a la vez, se **combinan** en una fila (junta estado/lugar/info con ` / ` y ` · `).

**Aviso manual (admin) + mTLS:** `admin_afect.py` = blueprint con formulario móvil `GET/POST /admin/afectacion`. Empuja FCM (topic `afectaciones`,
reusa `push_metrobus._push`) y escribe el override con `expira = min(now + AFECT_DUR_H h, 23:59 CDMX)` (default 7 h). Metrobús L1–L7 y Mexibús/ramales
(Mexicable NO). **Auth por certificado cliente (mTLS):** el panel vive en `https://geomb.duckdns.org:8443/admin/afectacion` (nginx `ssl_verify_client on`,
CA propia `/etc/nginx/certs/geomb-admin-ca.crt`); `/admin` **bloqueado (404) en el `:443`** público para que no se pueda falsear el header. El cliente importa
`geomb-admin.p12` (llave dedicada, NO la .jks de firma) → Chrome lo presenta solo. `ADMIN_TOKEN` queda solo como respaldo local. Flask confía en el header
`X-Client-Verify: SUCCESS` que pone nginx. Abrir puerto **8443** en el Security Group de AWS.

**Caducidad del feed:** `mexibus_afectaciones.computar_estado` y el estado Metrobús caducan con `MXB_ESTADO_TTL` (min, default 420 = 7 h; usar 300–540 = 5–9 h)
**y tope duro a las 23:59 CDMX** del día del post (`_fin_del_dia_local`, `zoneinfo America/Mexico_City`).

**Detección de ramal L3A:** en el parser RSS (`lineas_en_texto`), un post con `#ampliación` + línea 3 → **L3A (113)** (el `#MexibusLinea3` es la troncal). Igual que "Servicio Eléctrico"→L2A.

- Metrobús/CDMX publica GTFS-Realtime (VehiclePositions + **TripUpdates/arribos por estación** + alertas, ~30 s, registro en portal
  datos abiertos) → vía posible para arribos "tipo pantalla" (incluye unidades sin GPS). Pendiente de integrar.

## Servicio en pausa — `EstadoServicio.java` + `estado_servicio.json`
- Interruptor remoto para cuando el EC2 se apaga a propósito (costo). Vive en GitHub, NO en el EC2:
  `raw.githubusercontent.com/.../GeoMB/master/estado_servicio.json` (`Config.ESTADO_SERVICIO_URL`). Para pausar: editar
  ese archivo en **master** y poner `"pausa": true` (titulo/mensaje opcionales). raw de GitHub cachea ~5 min.
- Con pausa: `Backend.descargar()` falla al instante sin red, `SincronizacionService` no arranca (y se detiene si corría),
  `MapFragment` no muestra toast de error y `MainActivity` muestra el aviso UNA vez por arranque. Último estado en
  SharedPreferences (si no hay internet se respeta lo último sabido; por defecto sin pausa).
- Solo aplica a versiones de la app que ya traen `EstadoServicio`.

## Unidades en tiempo real
- `RealtimeRepository` baja `vehicles.json` (JSON, no .proto) → `UnidadReal` (con `velMs` m/s y `timestamp`). `speed` del feed en **km/h**.
- **Llegadas** (`Llegadas.java`): **por ubicación** — proyecta unidad y estación sobre la polilínea (`Linea.distanciaEn`), ETA =
  distancia / velocidad fija (`Config.LLEGADA_VEL_MS=5 m/s`). No hay feed de predicciones.
- **Animación** (`UnidadAnimador.java`, compartido mapa general + planificador): PEGA la unidad al **grafo** (`distanciaEn`→`puntoEn`,
  no dibuja GPS crudo) y avanza por **velocidad** entre updates, con corrección en cada update. Avanza al **60%** de la velocidad
  (`FACTOR_VEL=0.6`) para no sobrepasar y evitar "regresones". Detenidas (speed≈0) no se mueven. Sin línea o a >150 m del trazo → recta.
- **Filtro de fantasmas** (`RealtimeRepository.filtrarFantasmas`): descarta unidades cuyo `timestamp` está a >**240 s** de la unidad
  MÁS FRESCA del lote (referencia relativa, inmune a desfase de reloj). Sin timestamp → se conservan. Afecta mapa y llegadas.
- **Jornadas por route_id → letrero (en el SERVIDOR, dic-2026):** la interpreta `metrobus_app/jornadas_backend.py` y la app
  solo la consume de `/data/vehicles.json` (`line`/`origen`/`destino` + `"emergente": true`). Orden en el server: `routes.json` →
  GTFS estático de Sonda (`data/jornadas.json`, se regenera solo con cada liga nueva del estático) → aprendido del tiempo real para
  route_id fuera de todo catálogo = **circuitos emergentes** por manifestaciones (pareja ida/vuelta ±1 + terminales conocidas; se
  borra al cambiar de día CDMX). En la app `UnidadReal.emergente` → carta/píldora/snippet dicen **«Circuito emergente · Destino: X»**.
  Se quitaron `Jornadas.java`, `JornadasRt.java`, su test y `assets/jornadas.json`. Si la app cae al camino directo (sin servidor,
  `UnidadRtDirecto`), las rutas que no estén en el catálogo de la app salen sin letrero.

- **Interpretación local = función OCULTA** (`Modos.interpretacionLocal`, frase "Feed en el teléfono" en el panel
  personalizado + switch `sw_interp_local`). Por defecto `RealtimeRepository.fetch()` usa SOLO el JSON del servidor
  (`/data/vehicles.json`). Con la función activa: `UnidadRtEdge` (decodifica el GTFS-rt en el teléfono) → JSON del
  servidor → `UnidadRtDirecto`, y el mapa muestra el aviso "Interpretando datos en el teléfono".
- **Servicios de Mexibús en mapa/carta:** `ServiciosEstacion` (recuadros sobre el ícono y etiquetas de la carta) y
  `TrazoServicios` (trazo exprés partido por tramos con los colores de cada servicio intercalados). Colores según el
  **Manual de identidad gráfica MOVIMEX** (dic 2025, ver `docs/MOVIMEX_colores.md`) para las LÍNEAS (`mexibus.json`); los
  SERVICIOS (`servicios_mexibus.json`, `color`/`color_rosa`) usan los colores de las **páginas/letreros oficiales** de cada
  línea (dic-2026, a pedido del usuario): L1 TR-1 #76C442, TR-3 #009A3E, TR-1 Rosa (ordinario) #EC2C8C, TR-4 #D0021B; L2 Ordinario
  #E3262B, Exprés #22A64C, Rosa #E6007E; L3 Ordinario #1E9A4A, Exprés 1 #5B2C6F, 2 #F07D1A, 3 #1E7FD0, Rosa #E53940; L4
  Ordinario #F7941D, Exprés #5B2A86, Rosa #F23FCF. **Mixto** = servicio para hombres y mujeres = el ordinario/exprés (todas las
  líneas). Rosa: L1 solo ordinario (TR1 Rosa), L3 solo exprés; L2 y L4 ordinario y exprés (su rosa exprés va un tono más oscuro,
  `ServiciosEstacion.oscurecer`). `ServiciosMexibus.colorRosa(base, expres)` da el rosa oficial de cada línea (lista de
  rutas, tarjeta de horarios).
  Las líneas exprés (12X) ya no tienen marcadores propios en GeoMB (sí en CITI).

## Patios / unidades guardadas — `Patios.java` + `assets/patios.json`
- Patios/encierros ubicados con el feed GTFS-RT de Sonda de madrugada (2026-11-07, 02:00–04:00 CDMX, lecturas cada 10 min):
  grupos de ≥5 unidades detenidas a ≤150 m. Cada patio: `lat/lon/radio_m` (círculo envolvente) + `poligono` (envolvente convexa
  + 25 m) + `excluir` (círculos donde NUNCA es patio: andenes de terminal pegados, 50 m, y el carril del trazo que lo cruza, 15 m).
- **Guardada** = dentro de patio Y `velMs < 0.6` (`Patios.guardada`); si se mueve dentro del patio ya cuenta como en servicio.
- **Excepción de corredor** (patios con `excluir`: Constitución de Apatzingán, Júpiter, El Coyol): en esas zonas también cuenta como
  guardada si lleva ≥5 min ahí (sin alejarse >40 m) detenida o sin `route_id` (`Patios.estancadaEnCorredor`); se reinicia si arranca con ruta o se va.
- Usuarios normales solo ven unidades en servicio: `Patios.ocultar(ctx,u)` en `MapFragment.actualizarUnidades` (antes de `total++`
  → el contador cuadra; aplica igual en estilo CITI) y `RealtimeRepository.visibleParaUsuario` en `filtradas/deLinea/cuentaLinea`
  y en `RutasFragment.contarPorRuta`. `Llegadas.proximas` omite las guardadas para TODOS (no vienen a ninguna estación).
- Función de **suscripción** "unidades en patio": `Modos.verUnidadesPatio` (ahí se conectará el cobro). Mientras, frase secreta
  `FRASE_UNIDADES_PATIO` = "Encierro de madrugada" + switch para apagarla (se apaga con el modo personalizado).
- Recalibrar: repetir la captura nocturna y regenerar el JSON (los scripts quedaron fuera del repo); el feed directo no trae Mexibús.

## Favoritos en la cuenta — `FavoritosNube.java`
- Unidades guardadas (Room `economicos_favoritos`) y estaciones favoritas CITI (`EstiloCiti`, prefs) se guardan como campos del doc `usuarios/{uid}` (`favUnidades`, `favEstaciones`, `favTs`), el único que permiten las reglas de Firestore documentadas.
- Al abrir (MainActivity/CitiActivity, 1 vez por proceso): 1ª vez en el teléfono = unión; otra cuenta = la nube reemplaza; después, gana el `favTs` más nuevo. Cada cambio local sube todo (`update`, para que viajen las bajas).
- La alerta "avisarme cuando esté cerca" no se restaura activa en otro teléfono (solo el radio).

## Pendientes / ideas
- **L2 Express:** capturar patrón de paradas para rutearlo como variante.
- **TripUpdates GTFS-rt** de Metrobús para arribos "tipo pantalla" (unidades sin GPS) — registro portal + ingestión en backend.
- Animador en **couplets** (L2/L6/L7 ida/vuelta en calles separadas): hoy usa polilínea única `ruta`; afinar con sublínea por sentido.
- ETA de llegadas con **velocidad real** (ya se tiene `speed`) en vez de fija.
- Chips de la carta: mostrar la lista "A o B" (hoy muestran la terminal única; la voz sí da la lista en líneas lineales).
- Feed vehicles.json: ~57 unidades sin `line`; el filtro de fantasmas es cliente — idealmente también limpiar en el server.
- Pictogramas: existen por estación en Drive (PNG ~1 MB); pendiente bundlear los que falten y llenar `icono` en `mexibus.json`
  (el código ya usa el pictograma si está, y respaldo a anillo/punto de color). Mexicable sin pictogramas aún.
- Correspondencias Metrobús↔Mexibús declaradas en el nombre hoy solo etiquetan; forzar ruteo si se desea.

## Archivos clave (referencia)
- **`docs/INDICE_CODIGO.md`** (generado, `python3 scripts/graphify.py`): línea exacta de cada método/constante de los 8 archivos
  más grandes/acoplados (Planificador, MapFragment, RecorridoService, ManifestacionesService, PlanificadorFragment, Locuciones,
  GtfsRepository, Linea). Consultar ESTO primero para ubicar una función en un archivo grande, en vez de leerlo completo o
  grepearlo a ciegas -- ahorra contexto. Puede quedar desfasado tras refactors grandes; regenerar si las líneas no cuadran.
- Datos: `assets/mexibus.json`, `assets/horarios.json`, `assets/servicios_mexibus.json`, `lineas/estaciones/segmentos/sublineas.json`.
- Horarios de Mexibús: `Horarios.conServicios(ctx, linea)` es la lista que ven el usuario (tarjeta «Servicios y horarios», pantallas Citi de horario, lista de rutas). Suma el exprés 12X, nombra cada ruta con su código oficial (`Ruta.servicio`: TR1/TR3/TR3 Rosa/TR4 en L1, casando terminales con `servicios_mexibus.json`) y agrega los rosas de `_prefijos: Rosa` que `horarios.json` no trae (L2/L4: rosa ordinario y rosa exprés) sin horario (`tieneHorario()` = false, nota «horario no publicado»).
- Núcleo: `GtfsRepository`, `Planificador`, `RutasMixtas`, `Servicios`, `ServiciosMexibus`, `Horarios`, `Linea` (`distanciaEn`/`puntoEn`).
- Tiempo real: `RealtimeRepository`, `UnidadReal`, `UnidadAnimador`, `Llegadas`, `MapFragment`, `PlanificadorFragment`.
- Recorrido/voz: `RecorridoService`, `DescargaVoz`, `Locuciones`, `Tipografia`, `Iconos`.
- Afectaciones: `MensajesService`, `ManifestacionesService`, `AfectMexibusFeed`, `AfectacionesMexibus`, `Manifestaciones`.
- Backend (repo `metrobus_app`): `app.py` (Flask/panel fusión), `admin_afect.py` (panel mTLS), `push_metrobus.py` (estado Metrobús + FCM),
  `mexibus_afectaciones.py` (RSS Mexibús), `didit_backend.py`, `tts_backend.py`, `deploy_backend.sh`, `requirements.txt`, `mexibus-afectaciones.service`.

## Verificación de identidad LOCAL (dic 2026) — Didit retirado de la app
- `IdentificacionActivity`: foto de la identificación (cámara) → OCR en el teléfono (ML Kit `text-recognition`, sin red)
  → `NombreIdentificacion.extraer` (INE: renglones bajo "NOMBRE" = paterno/materno/nombres; pasaporte: APELLIDOS/NOMBRES).
- La foto queda solo en `filesDir/identificacion/identificacion.jpg`; la app usa únicamente el nombre (`Verificacion.nombre`)
  para firmar reportes (correo, PDF y reportes de velocidad guardados). `Verificacion.borrar` al eliminar la cuenta.
- `DiditKYC.java` eliminado. El blueprint `didit_backend.py` del servidor ya no lo usa la app.
- **Confirmación facial OBLIGATORIA** (`RostroActivity`, tras confirmar el nombre): CameraX frontal + ML Kit
  `face-detection` (tracking, ojos/sonrisa, giro). Prueba de vida con retos al azar (parpadear + girar o sonreír) sobre
  la MISMA cara rastreada y una sola persona en cuadro; luego, de frente, se compara con el rostro de la foto de la
  identificación: alineación por ojos a la plantilla ArcFace 112×112 (`RostroMath.similitud`) → MobileFaceNet
  (`assets/mobilefacenet.tflite`, LiteRT 1.4.2, entradas NCHW RGB [0,1] img1/img2 → huellas [2,128], Apache-2.0) →
  coseno ≥ `RostroMath.UMBRAL` (0.35; misma persona ≈0.6, distintas ≈0.0–0.1). Hasta 6 comparaciones por intento,
  45 s, 3 intentos. La selfie NUNCA va a disco (solo memoria, `recycle()`); se guarda solo `kyc_rostro=true`.
  `Verificacion.verificado()` exige `kyc_rostro`: las verificaciones anteriores (Didit / solo nombre) deben repetirse.
  Guava 32.1.3-android en compileClasspath (ListenableFuture de CameraX; en runtime ya venía por Firestore).
- Exceso de velocidad: límite 60 km/h con tolerancia del 6 % (63.6; pedido 5–7 %) no sostenida más de 1 min (`EpisodioVelocidad.esExceso`);
  dentro de la tolerancia no hay aviso ni reporte. El PDF marca inicio (verde) y fin (rojo) del episodio.

## Pantalla de carga: perfil del desarrollador (dic 2026)
`SplashActivity` muestra, después del logo de GeoMB, el paso `splash_dev` ("Desarrollado por" + logo **AG Developments**
en tarjeta blanca, `QUEDA_DEV_MS=2200`); el mismo logo va en Configuración → Acerca, bajo la versión. El logo es `drawable/logo_ag_developments.xml` (vector generado desde el SVG: navy
`#14213D` + flecha naranja `#F59E0B`). En la web del EC2 los SVG viven en `metrobus_app/icons/dev/` (versión `_oscuro` en
el pie de `templates/base.html` y del mapa `index.html`); `deploy_backend.sh` ya sube plantillas, `index.html` e `icons/dev`.
La política de privacidad (`metrobus_app/templates/privacy.html`, `/privacy`) es ahora **general del desarrollador**
(Abraham Gutierrez Developments): parte general (responsable, principios, transferencias, seguridad, menores, ARCO,
cambios) + parte **por aplicación** (`#geomb`). Una app nueva = agregar su bloque `app-head` + tarjetas en "Por aplicación".
Términos y condiciones web: `templates/terms.html` (`/terms`, alias `/terminos`), mismo esquema general + por app; página
del desarrollador `templates/desarrollador.html` (`/desarrollador`, alias `/developer`) = "Sitio web" de Play Console. Rutas
en `account_deletion.py`. En la app: botón "Términos y condiciones" en Configuración (`Config.TERMS_URL`).

## Ilustraciones frontales con número económico (dic 2026)
`Frontales.java`: 28 frentes (el Sunwin iEV8 lo dibujamos desde una foto) (`res/drawable-nodpi/frontal_*.webp`, 720 px) con el económico pintado en el cuadro blanco del
parabrisas (Tipo Metro) + franja inferior con el número en **negativo** (`recuadroNegativo`, fondo `#10233A`). Cajas en
fracciones del original (medidas a mano; `sintetica=true` = el dibujo no trae cuadro: CAIO Mondego, Yutong ZK6120). `clave(marca, modelo)`
compara contra modelos.csv tolerando erratas (CIAO→CAIO, Zhongthong, BYB, "7367 UpGrade"…); ZK6260BEVG usa el frente del
ZK6180BEVG. `CartaUnidad` muestra el frontal y, si hay foto (URL del CSV), la foto lo sustituye al bajar. Scania Comil Doppio (RTP 61–80) dibujado desde
foto de la unidad 76 (cuadro abajo junto al poste central). Dic 2026 (desde fotos del usuario, script en scratchpad `fr2/modelos.py`):
Zhongtong N12 (9502 y 9521 — el catálogo dice "N10" pero en MB solo hay N12), Sunwin SWB6808 (9512), Busscar Optimuss
E-Pluss (9508), Scania Citywide (9504), IUSA Balam (9509) y Yutong ZK6120/ZK6126 rehecho (9506 y L4 4001–40xx).
SWB6188 (L2 9301) usa el frente del iEV18/27. BYD B87S01 (9527) y King Long XMQ6601 (9511) ya tienen frente; todos los modelos del catálogo tienen ilustración. Logos de parabrisas y emblemas (MI+MB+SOY ELÉCTRICO, escudo CDMX, Zhongtong, Yutong, BYD) salen del arte oficial que pasó el usuario (los Volvo CISA 1123–1146 ya traen modelo en el Drive: 7300 UpGrade Ventura). San Marino: cuadro original
muy chico, se dibuja uno más grande encima (`sintetica`). El mismo recuadro negativo va DEBAJO del marcador de la
unidad en rastreo (`MapFragment.dibujarRecuadroEconomico`; lienzo crece arriba/abajo por igual para no mover el ancla).
**Letrero de destino:** todos los webp traen el letrero de ruta APAGADO; `Frontales.LETRERO` guarda su caja (fracciones,
medidas con `scratchpad/dest/detecta.py` y revisadas a ojo) y `conNumero(..., destino)` lo enciende con el destino del viaje
(`UnidadReal.destino`, del GTFS por ruta/dirección) como matriz de LEDs blancos (`pintarDestino`: 9 filas, o 2 renglones de 7
si no cabe; sin acentos) en la tarjeta (`CartaUnidad`). En el MAPA el letrero va ENCIMA del marcador como etiqueta
legible (`MapFragment.cerrarIcono`: fondo negro, LED blanco, franja del color de la línea, 1–2 renglones, ≤ ~96 dp) con
zoom ≥ 15 o si la unidad está en rastreo, y además encendido en el letrero de la ilustración (`Frontales.destinoEnMapa`;
con puntos LED si caben, si no texto liso condensado); el icono se redibuja si cambia línea/destino (`firmaIcono`).
**Sin desencimado de unidades** (quitado dic-2026 a pedido del usuario: no ayuda a la precisión): cada icono se ancla
siempre sobre la posición real de la unidad (`ponerIcono` → `setAnchor(0.5, ay)`), aunque se traslapen. Zoom máximo
del mapa 21 (`ZOOM_MAXIMO_MAPA`); las estaciones dejan de crecer en 18 (`ZOOM_MAXIMO`).
**Parte superior = vidrio:** en casi todas las unidades el letrero va DETRÁS del vidrio (franja negra = vidrio con fondo
negro). A 35 frentes se les agregaron reflejos de vidrio en esa franja (`scratchpad/dest/vidrio_sup.py`, post-proceso
sobre el webp; si se re-exporta un frente desde `fr2/modelos.py` hay que volver a correrlo). N12, Busscar Optimuss y
King Long llevaban el letrero flotando en el vidrio claro: ahora la parte alta del parabrisas es negra tras el vidrio
(`Lienzo.franja_vidrio`); a la Karsan Jest se le puso marco negro alrededor del letrero. Solo la Doppio queda sin
franja (letrero en marco del techo rojo, como en la foto).
Logo CDMX 2024 (escudo + mapa-corazón + «Ciudad de México / Capital de la transformación») en los frentes de 9527 (BYD),
9516 (Volvo 7800 biarticulado) y 9507 (Zhongtong LCK6270, sobre el vidrio con fondo negro): es la versión oficial en blanco
con el corazón a color que mandó el usuario (`oficial/cdmx_2024.png`); y además se dibuja AL VUELO (`Frontales.pintarLogoCdmx`, tabla `LOGO_CDMX`,
recurso `logo_cdmx_2024.webp`) en la carta de toda unidad de las series **93xx, 95xx y 97xx** (`llevaLogoCdmx`), en los 16
frentes que usan esos modelos. No se pinta en la ilustración porque el frente se comparte con otras series (p. ej. la
Yutong ZK6180 de las 94xx no lo lleva). En N12, B12S y B27S tapa antes el logo de la administración anterior.
Verificado con fotos: las 97xx llegaron SIN el logo (entrega ene-2025: 9751/9752/9781) pero hoy lo traen en el frente
(fotos del usuario de 2026: 9702, 9703, 9781, 9782 y también 9523-B), igual que 9521, 9527 y el Sunwin biarticulado de L1.
La calcomanía real es compacta (escudo + corazón del alto del cuadro «mi» y el texto debajo, proporción ~1.13:1), así que
el recurso se armó así (`scratchpad/oficial/cdmx_2024_calca.png`) y va pegado a la izquierda del grupo «mi MB Soy eléctrico».
95xx verificadas UNA POR UNA con fotos que mandó el usuario (dic-2026) → `Frontales.CON_LOGO_95`: SÍ en el frente 9507
(la Zhongtong; el número antes fue de una Foton piloto), 9513, 9516–9521, 9523–9525, 9527, 9529, 9541, 9543. NO en su foto: 9501–9506, 9508–9512, 9515, 9522 (casi todas fotos de antes de 2025; si alguna se
rotula después, agregarla a la lista). 9514 y 9542 sin foto (la foto del iEV8 con dragón que parecía la 9542 es la «5057…») → sin logo.
97xx: toda la serie (confirmado). 93xx: lista por unidad `CON_LOGO_93` — SÍ 9304 (Yutong articulado; ahí la firma va a la
izquierda con una LÍNEA DIVISORIA vertical antes del «mi», distinta a las 97xx); NO 9339, 9341 (Sunwin articulados, frente
solo con MB/«Soy eléctrico», sin «mi»), 9380 (Yutong). Las 93xx no están en el catálogo del SERVIDOR; las confirmadas por
foto van en `assets/modelos.csv` (9301/9339/9341 Sunwin SWB6188, 9304/9380 Yutong ZK6180BEVG; el remoto no las pisa porque
no trae filas 93xx). La serie 93xx corre en **L2** (Tepalcates – Col. Del Valle). Empresas (dato del usuario): 9302–9306
CE4-17M, 9301 y 9328–9341 TSAJJ, 9379+ COPSA (4.ª columna `empresa` del CSV). Las no fotografiadas toman el modelo de su lote
(CE4-17M y COPSA → Yutong ZK6180BEVG; TSAJJ → Sunwin SWB6188) — supuesto, corregir con foto. GTFS-RT dic-2026: 9303–9306, 9379, 9382.
No existe ninguna 9700; «volvo_7900» es la clave del dibujo que usa la 9501 (el catálogo dice Volvo 7900 Electric, sin logo de
gobierno). CONFIRMADO con fotos del usuario: la 9501 SÍ es Volvo 7900 Electric (emblema Volvo, frente negro «mi MB Soy
eléctrico», sin logo de gobierno). Un cambio a emblema Yutong se revirtió.
Dic-2026 (pedido del usuario): `volvo_7900` se REHIZO a partir del dibujo del CAIO Luminus (`scratchpad/r3/v7900.py`) con las
fotos de la 9501/9505 de referencia: parabrisas de una pieza (sin poste), limpiadores en reposo, espejos negros, faros LED
blancos con punta ámbar, «mi MB Soy eléctrico» en la franja negra bajo el vidrio; cuadro del número y letrero = los del Luminus.
El dibujo ANTERIOR del 7900 (caja cuadrada) con el emblema Yutong pasó a ser `yutong_zk6120` (+ `_banda`), por indicación
del usuario (9506 y L4 ZK6126).
Zhongtong N12: el panel del emblema era un trapecio GRIS (58,57,64) de esquinas rectas que se veía hundido. Rehecho según las
fotos de 9521/9502 (`scratchpad/n12/ovalo.py`): arriba ancho y recto, esquinas superiores muy redondeadas, lados curvos que
bajan a un borde inferior más angosto (efecto de óvalo), negro (38,38,42) con filo claro, barra cromada con degradado en el
tercio superior, emblema oficial al centro y 4 luces diurnas en diagonal SOBRE el panel.
Faros N12 (`scratchpad/n12/faros.py`): carcasa plateada en CUÑA (lado exterior vertical, borde superior que baja hacia el
centro siguiendo el rojo, punta interior), 3 focos en diagonal (direccional chica ámbar + 2 grandes) y luz de niebla
rectangular aparte abajo en la defensa, como en las fotos.
Yutong ZK6180 (frente negro, 94xx/97xx): por indicación del usuario lleva SOLO el lockup oficial «mi MB» (sin «Soy
eléctrico»), centrado ARRIBA del emblema Yutong (`scratchpad/yut/pon3.py`); la firma de gobierno y la línea divisoria de
las 97xx se recalcularon a 2X a la izquierda de ese «mi» (X = 4.6 px).
Yutong LE (frente ROJO) = la 9505: «mi»/MB oficiales en tono rojo (`mi_ext`/`mb_ext`) + «Soy eléctrico» (rehace.py, variante
ext). El catálogo dice ZK6180BEVG a secas, así que `Frontales.FRENTE_POR_UNIDAD` / `modeloFrente(numero, modelo)` la manda
a la ilustración LE (tarjeta y marcador del mapa) sin cambiar el texto del modelo.
Frentes NEGROS sin logo de gobierno (dic-2026, referencia del usuario): variante `<clave>_banda` de volvo_7900, zhongtong_n12,
karsan_jest, scania_citywide, sunwin_swb6808 y yutong_zk6180 con «mi | MB | Soy eléctrico»: el par «mi MB» BLANCO SIN FONDO
que mandó el usuario (`scratchpad/yut/mimb.png`, trae su propia separación) + texto blanco, directo sobre el negro. Se probó
con banda roja y con los cuadros en rojo; el usuario pidió quitar el contenedor y luego usar la versión blanca. Texto a 2.74X
del MB; «mi» en el mismo lugar que antes; el grupo blanco se
borra con inpaint y en N12 se tapa el logo viejo. `Frontales.claveUnidad(marca, modelo, numero)` elige la variante cuando
`!llevaLogoCdmx(numero)` (tarjeta y mapa: `baseMapaClave`/`numeroEnMapaClave`/`destinoEnMapaClave`). Las unidades CON logo
siguen con su frente normal. Scripts: `scratchpad/banda/banda.py` + `aplica.py`. 9505: se restauró el emblema Yutong (el
inpaint de rehace le había corrido rojo encima).
Grupo «mi | MB | Soy eléctrico» OFICIAL (dic-2026): en los 13 frentes con «mi» se borró el grupo dibujado (inpaint) y se
pegaron las piezas oficiales que mandó el usuario (`oficial/mi|mb|tx.png` blancas y `mi_ext|mb_ext` exteriores, recortes del
archivo oficial 4096×2160) con el acomodo de ese archivo: mi |1.22X| MB |2.74X| texto (29.4X×10X); emblema de marca
(Sunwin Ø, IUSA, BYD) conservado entre piezas a 2.74X. Esquina superior izquierda del «mi» sin cambio (la tabla del logo
de gobierno sigue valiendo), salvo BYD B12S, que se redujo para no llegar a los faros. Script: `scratchpad/lock/rehace.py`.
Línea divisoria (`llevaDivisorCdmx`): 97xx y 9304 llevan una línea vertical clara a la mitad del hueco de 2X entre la
firma y el «mi» (alto = el del logo, grosor 0.22X), como la calca de la 9304.
Tamaño/posición según la retícula del **Manual MI 2025** (tomo 1, pp. 15–17: «mi» = 10X, módulos a 1X, área de protección
2X): X = alto del cuadro «mi» medido en cada frente / 10; la firma de gobierno mide 10X de alto (misma banda que el «mi»,
alineada arriba y abajo) y va a su izquierda a 2X (fuera del área de protección). Excepciones: IUSA Balam (el faro está
pegado al «mi» → firma DEBAJO del «mi», a 2X, centrada, como la variante apilada del manual) y King Long (2X, alineada
arriba, alto recortado para librar la moldura blanca). Frentes SIN «mi» (Yutong ZK6120, CAIO Luminus, BYD B27S) y los
horneados (BYD B87S01, Volvo 7800, Zhongtong LCK6270) conservan su posición. Los cuadros «mi» medidos y el script están en
`scratchpad/logo/` (`mi_cuadros.json`, `manual.py`). Los espacios «mi»|MB|«Soy eléctrico» vienen horneados en cada ilustración.

## Sesión 2026-12-06 — logos oficiales, sistemas siempre activos, renders
- **Logos de gobierno sin caja blanca** (Manual MI 2025 CDMX y Manual MOVIMEX Edomex: en fondos
  monocromáticos los logos van en blanco). Splash: firma apilada `logo_gob_cdmx_mb_blanco`
  (CDMX | SEMOVI | MI + MB, el mapa-corazón a color), `logo_semov_edomex_blanco` y
  `logo_movimex_sistemas_blanco` (MOVIMEX → Mexibús → Mexicable, jerarquía del manual). Configuración:
  mismas firmas a color en claro y en blanco en `-night`. Logo AG Developments: versión blanca en el
  splash y `drawable-night/logo_ag_developments` (sin tarjeta).
  - **Dic 2026: ya NO hay escudos ni firmas de gobierno** (son imagen institucional; GeoMB es independiente).
    «Información oficial de» va por entidad: nombre de la dependencia en texto + logos de transporte
    (`logo_mi_mb[_blanco]` = MI + MB recortados; `logo_movimex_sistemas[_blanco]`). Se borraron
    `logo_gob_cdmx_mb*` y `logo_semov_edomex*`. Permiso de iconografía pedido por correo a Metrobús y SEMOV.
- **Mexibús y Mexicable siempre activos**: `Modos.mostrarMexibus/mostrarMexicable` devuelven true; se
  quitaron los interruptores de Configuración (las preferencias viejas se ignoran).
- **Estado del servicio**: el panel del EC2 manda `partes` en las filas combinadas; la app pinta una
  tarjeta por parte y, si no vienen, oculta la fila combinada cuyas partes ya llegaron
  (`Manifestaciones.esCombinadaRepetida`).
- **Renders** de módulos en `docs/play_store/renders/` (Robolectric NATIVE graphics, es-MX, 411×891dp
  xxhdpi). El arnés NO está en el repo (añadía robolectric 4.16 + mavenLocal); el mapa de Google no
  dibuja fuera de un dispositivo, por eso no hay render del mapa.

## Bloqueo de acceso por dispositivo y red (dic-2026)
- Backend `admin_bloqueos.py` (panel `:8443/admin/bloqueos`, mTLS): bloquea un ID de dispositivo o una IP/CIDR; responde 403
  `acceso_bloqueado` en `/data/*` y `/api/*` (libres `/data/acceso.json`, `/data/version.json`, `/api/account/delete`).
- App: `Backend` manda `X-Device-ID` (lo fija `GeoMBApplication`) en todas sus consultas; un 403 `acceso_bloqueado` marca
  `AccesoBloqueado` al instante. `AccesoBloqueado` (mismo patrón que `ActualizacionObligatoria`) lee `Config.PATH_ACCESO` al arrancar,
  guarda el último estado y se levanta solo si el servidor deja de reportarlo. `MainActivity`/`CitiActivity` muestran un aviso fijo
  (motivo + contacto + enlace a eliminar cuenta; botones «Ver términos» y «Salir»). `RealtimeRepository` no descarga nada bloqueado.
- Términos/Privacidad actualizados al 10-dic-2026 (uso para fines propios sin autorización, cita de la fuente «Fuente: GeoMB»,
  actualizaciones obligatorias, suspensión y bloqueo).


**Correspondencias Metrobús con zona tipo Indios Verdes (dic-2026).** La Raza L1 (techo largo al norte, ~70 m),
Pantitlán L4 y Calle 6 L4 (cama baja; un andén por sentido sacado del GTFS estático de Metrobús: "Pantitlán."/"Calle 6"
al poniente, "Pantitlán"/"Calle 6 (ret)" al oriente). `Planificador.plataformaL4Oriente` mueve la parada al andén del
sentido y `corredorZona` les da zona: llegada angosta (20 m) y la correspondencia se anuncia ya caminando al otro sistema.
Test: `CorrespondenciasMetrobusZonaTest`.

## Tipografías y licencias (dic 2026)
- **Movimex (Mexibús/Mexicable, iconografía nueva):** `res/font/montserrat_black.ttf` = Montserrat 900 estática (SIL OFL 1.1,
  licencia en `assets/licencias/OFL_Montserrat.txt`, crédito en Agradecimientos). Sustituye a Gotham Black (comercial de
  Hoefler&Co: NO volver a meterla). `Tipografia.movimex()`; va sin letter-spacing (es ~5 % más ancha que Gotham).
- **Tipo Metro** (`tipo_metro.otf`): metadatos dicen "propiedad de SEMOVI / Lance Wyman". **Rounded Elegance**: Douglas Charles Cunha.
  Uso de logos/pictogramas oficiales solo nominativo; permisos pendientes (CDMX: autorizacionimagen@cdmx.gob.mx, Dirección de
  Identidad Gráfica, CGCC; Edomex: dictamen técnico de la Dirección General de Mercadotecnia / Coord. Gral. de Comunicación Social).

### Empresas operadoras (Configuración → Más información)
- Sección "Empresas operadoras de Metrobús" (`ConfiguracionFragment.empresaMb`): 17 empresas según el directorio que publica
  Metrobús (convocatoria de conductores), con razón social y líneas. Se listan aunque no tengan redes (`Cuenta.fija`).
- Solo se enlaza lo que publica la propia empresa: CE4-17M y CITEMSA (sitio web), MIV (sitio y redes de su grupo, Mobility ADO).
  RTP: logo del Manual MI (cap. 07, p. 422: cuadro verde Pantone 368 C con las siglas en blanco), sin enlace (su sitio no respondió al verificar). No se ponen correos ni teléfonos personales del directorio.
- Logos `drawable-nodpi/emp_*.png` (192 px, sin fondo (transparente), en positivo; en modo oscuro van sobre una placa clara): del directorio PDF; CE4-17M, CITEMSA y CCA (linea4.com.mx, versión roja actual) del sitio de cada una; CISA con el logo a color de grupocisa.com.mx; CARSA, COPSA, CORENSA, MIV, OL7, RECSA (versión roja), Skybus y VYCSA con versiones de internet que encontró el usuario (misma marca que el directorio); TSAJJ con el logo nuevo (negro, geométrico) que dio el usuario, distinto al del directorio. CTT (rojo y arena) y CURVIX (logotipo actual de su Instagram @curvix_mb) de imágenes del usuario; CURVIX enlaza su Instagram @curvix_mb. COPATTSA: se queda el del directorio, confirmado con foto de una unidad. Regla: si el logo publicado en internet es la misma marca en otros colores, se usa el de internet. Grupo CISA (CISA, VYCSA, CCA, Skybus, CORENSA) solo publica el logo del grupo.
- Mexicable (mexicable.com) se agregó a "Operadoras de Mexibús y Mexicable".
- Significado oficial de cada estación de Metrobús L1–L7 (`assets/significados_estaciones.json`, de los mapas de línea de metrobus.cdmx.gob.mx; informe en `docs/significados_estaciones.md`): se muestra en el recuadro «¿Sabías que…?» (`view_significado.xml`, fondo tenue + barra del color de la línea, `SignificadosEstacion.pintar`) en la carta de estación del mapa (con scroll), en la lista de Líneas (botón de libro → diálogo) y en «Estimaciones de llegadas» del estilo CITI (siempre en colores claros); la web replica el recuadro en su carta. Sin texto oficial o con texto cortado («Parcial»), no se muestra; nunca se completa a mano.
- Pictograma de Ciudad de los Deportes (L1, `ic_est_1_26`): estadio con la «C» y la «D» (oficial desde el 7 ago 2025), reemplaza al toro.
