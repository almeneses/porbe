# Máquinas de estado e invariantes de Porbe

Documento vivo. Última revisión: **2026-12-12**. Cubre el backend Spring Boot, el servicio de WhatsApp (Node) y las restricciones de PostgreSQL.

La aplicación no tenía un modelo explícito de estados: varios ciclos de vida vivían en columnas de texto, en banderas booleanas y en la convención de que "nadie iba a llamar dos veces". Este documento fija esas máquinas, distingue los invariantes que el código impone de los que solo asume, y registra los estados ilegales que eran alcanzables.

Convenciones:

- **Impuesto**: el código o la base rechazan la transición.
- **Asumido**: el código confía en que la transición no ocurre (por orden de llamadas, por una sola instancia o por un uso concreto).
- **Alcanzable**: hay un camino real (reintento, concurrencia o reinicio) que llega a ese estado.
- Los números entre paréntesis remiten a los issues de GitHub.

Cada máquina tiene su diagrama generado con Archify: una imagen fija para lectura rápida y una versión interactiva con tema claro/oscuro, zoom y exportación. Las fuentes citadas en cada diagrama apuntan al código de este repositorio en el commit `69ebcce`.

- [Informe](diagrams/informe.html) · [Entrega](diagrams/entrega.html) · [Programación semanal](diagrams/programacion.html) · [Precio y cierre](diagrams/precio.html)
- [Indicación de IA](diagrams/ia.html) · [Importación](diagrams/importacion.html) · [Operación](diagrams/operacion.html) · [WhatsApp Web](diagrams/whatsapp.html) · [Bolsillos](diagrams/bolsillos.html)

---

## 1. Ciclo de vida del informe

**Dónde**: tabla `portfolio_report`, columnas `status` y `delivery_status`. Clase `PortfolioReport`, servicio `PortfolioReportService`.

![Ciclo de vida del informe](diagrams/informe.png)

*[Abrir el diagrama interactivo](diagrams/informe.html).*

```
                 markReady (imagen + PDF + fecha)
   (nuevo) ──► GENERATING ──────────────────────► READY ──► READY (reenvíos)
                   │                                 │
                   └── markFailed (motivo) ──► FAILED │
                                                     └── markDelivery
                                                         NOT_CONFIGURED
                                                            │
                                                            ▼
                                                         PENDING ──► SENT
                                                            │
                                                            └──────► FAILED
```

### Transiciones

- **Creación → `GENERATING`**: el constructor guarda el informe antes de calcular o renderizar.
- **`GENERATING` → `READY`**: solo con imagen y PDF no vacíos y fecha de generación. La entrega sigue en `NOT_CONFIGURED`.
- **`GENERATING` → `FAILED`**: cualquier error de cálculo, IA o render. El motivo es obligatorio.
- **`READY` → `READY`**: la generación es terminal. Un informe listo no se puede volver a marcar listo ni degradar a fallido.
- **Entrega**: `NOT_CONFIGURED → PENDING → SENT | FAILED`. Un reenvío manual vuelve a `PENDING` y luego a `SENT` o `FAILED`.
- **`FAILED`**: terminal. Reintentar significa crear un informe nuevo, no revivir la fila.

### Invariantes

1. **I-R1** — `READY` implica imagen, PDF, tamaños mayores que cero y `generated_at`.
2. **I-R2** — `GENERATING` no tiene artefactos ni entrega iniciada.
3. **I-R3** — solo un informe `READY` registra estados de entrega.
4. **I-R4** — `FAILED` siempre explica el motivo y nunca figura como enviado.
5. **I-R5** — los binarios de un informe `READY` son inmutables.

I-R1 a I-R4 estaban asumidos; desde este cambio son **impuestos** por guardas en la entidad y por restricciones `CHECK` en la base (migración `V16`). I-R5 se impone con la guarda de `markReady` (no se puede repetir).

### Estados ilegales que eran alcanzables

- `READY` sin artefactos: la base lo permitía; el dominio también. Corregido (28).
- `FAILED` con `delivery_status=SENT`: la base lo permitía. Corregido (28).
- `READY → FAILED`: la guarda de la expiración de la reserva de IA ya comprobaba `GENERATING`, pero el método no lo impedía. Corregido (28).
- `markFailed(null)`: dejaba un informe fallido sin mensaje; ahora hay mensaje por defecto.

### Estados que solo aparecen si el proceso muere

- `GENERATING` eterno tras un reinicio: no había reconciliación. Corregido (24).
- `PENDING` eterno de entrega: igual. Corregido (24).

---

## 2. Entrega del informe

**Dónde**: `portfolio_report.delivery_status`, `PortfolioReportService.deliver*`, `PortfolioReportDeliveryProvider`.

![Entrega del informe](diagrams/entrega.png)

*[Abrir el diagrama interactivo](diagrams/entrega.html).*

```
Informe (resumen)
NOT_CONFIGURED ──(hay destinatarios y canal)──► PENDING ──► SENT
       ▲                                          │
       └──(sin destinatarios o canal apagado)─────┤
                                                  └────────► FAILED

Por destinatario (portfolio_report_delivery)
(sin fila) ──claim──► PENDING ──► SENT   (terminal: no se repite)
                         │
                         ├──► FAILED ──(reintento)──► PENDING
                         └──(5 min sin confirmar)──► se puede reclamar
```

### Invariantes

1. **I-E1** — solo se entrega un informe `READY`.
2. **I-E2** — antes de llamar al proveedor externo se persiste `PENDING`.
3. **I-E3** — el resultado final resume cuántos destinatarios activos recibieron el informe.
4. **I-E4** — un fallo de un destinatario no impide intentar los demás.
5. **I-E5** — una sola fila por informe y teléfono (`uq_portfolio_report_delivery`).
6. **I-E6** — un `SENT` es terminal: no se vuelve a enviar a ese teléfono.
7. **I-E7** — un `PENDING` con menos de 5 minutos pertenece a otra petición y se omite; uno vencido se puede reclamar.

### Entrega por destinatario (issue 29, corregido)

El resumen del informe sigue existiendo para la interfaz, pero la verdad de quién recibió qué vive en `portfolio_report_delivery`. Un reintento reclama solo los teléfonos sin `SENT`; el que ya recibió el informe no vuelve a recibirlo. Si el proceso muere con filas `PENDING`, el reconciliador de arranque las marca `FAILED` y el siguiente intento las retoma.

La prueba `PortfolioReportDeliveryTest` fuerza el fallo del primer destinatario, confirma el segundo, reintenta y verifica que el segundo no se envía otra vez. La lección de producción: había 14 informes con entrega `FAILED`, así que el escenario era real.

---

## 3. Programación semanal

**Dónde**: `market_data_schedule.last_run_*` y `portfolio_report_schedule.last_run_*`. Clase base `WeeklySchedule`. Clases `MarketDataScheduleService` y `PortfolioReportScheduleService`.

![Programación semanal](diagrams/programacion.png)

*[Abrir el diagrama interactivo](diagrams/programacion.html).*

```
        claimIfDue (enabled + día/hora + sin ejecución hoy)
  null ─────────────────────────────────────────────► RUNNING
                                                         │
                                                         ├──► SUCCESS
                                                         ├──► PARTIAL
                                                         └──► FAILED
```

### Invariantes

1. **I-P1** — como máximo una ejecución por fecha local y por programación. La fecha se deriva de `last_run_at`.
2. **I-P2** — `RUNNING` se persiste antes de empezar el trabajo, para que un segundo sondeo no lo repita.
3. **I-P3** — una ejecución interrumpida se reconcilia al arrancar (24).
4. **I-P4** — dos instancias que comparten base no reclaman la misma ejecución (26).

I-P1 e I-P2 estaban asumidos por el orden de llamadas del planificador (`fixedDelay`, un solo hilo). I-P4 se impone ahora con `SELECT … FOR UPDATE` (`PESSIMISTIC_WRITE`) dentro de la transacción del reclamo.

### Comportamiento deliberado

- Una ejecución `FAILED` **no se reintenta el mismo día**; el siguiente intento es la semana siguiente. Evita bucles contra un proveedor caído, pero pierde la semana si el fallo fue transitorio.
- Si el reloj retrocede o cambia la zona horaria, `isDue` podría reclamar dos veces la misma fecha. Asumido: el reloj del servidor es estable.
- `last_run_status` es texto libre en el dominio; la base ahora solo admite `RUNNING`, `SUCCESS`, `PARTIAL`, `FAILED` o nulo (28).

---

## 4. Precio diario y cierre definitivo

**Dónde**: `market_price_daily.final_close`. `MarketDataPersistenceService`, `MarketPriceDailyRepository`.

![Precio diario y cierre definitivo](diagrams/precio.png)

*[Abrir el diagrama interactivo](diagrams/precio.html).*

```
   (sin fila) ──► PROVISIONAL ──► FINAL ──► FINAL (corrección del cierre)
                       ▲            │
                       └────────────┘
                    (ya no permitido)
```

### Invariantes

1. **I-M1** — una fila por instrumento y fecha (`uq_market_price_daily_instrument_date`).
2. **I-M2** — `close` siempre existe y los precios no son negativos (restricciones de `V4`).
3. **I-M3** — `final_close=false` significa que la sesión aún no terminó o que el proveedor puede corregir el valor; `true` significa cierre confirmado.
4. **I-M4** — un cierre definitivo puede corregirse con otro definitivo, pero **nunca** se degrada a provisional (25).

I-M4 era el invariante roto: el upsert reemplazaba la fila completa, incluida la bandera. Una sincronización concurrente o con retraso podía escribir una vela intradía encima de un cierre confirmado, y el informe semanal volvía a marcar "precios provisionales". Ahora el `UPDATE` se omite en ese caso; el `INSERT` conserva la garantía atómica.

### Supuestos no impuestos

- El proveedor no devuelve fechas futuras. Stock Analysis las rechaza explícitamente; Yahoo Finance no se valida en el cliente. Una vela con fecha futura sería aceptada y afectaría la valoración.
- Un cambio de proveedor puede reemplazar un cierre definitivo por otro del nuevo proveedor; se considera una corrección legítima.
- No se borran precios históricos: la serie crece y conserva lo anterior aunque un proveedor deje de cubrirlo.

---

## 5. Reserva de la indicación de IA

**Dónde**: `portfolio_report_ai_guidance`, clases `PortfolioReportAiGuidance` y `PortfolioReportAiGuidanceService`.

Estados derivados: `NONE` (texto vacío), `PENDING` (`revision > usedRevision`), `USED` (`usedRevision >= revision`).

![Reserva de la indicación de IA](diagrams/ia.png)

*[Abrir el diagrama interactivo](diagrams/ia.html).*

```
NONE ◄──── cancelar ──── PENDING ──── generar informe ────► USED
  ▲                        │                                  │
  └──── guardar texto ─────┘◄──── nueva indicación ───────────┘

Reserva: claimedReportId = null ──claim──► reportId (10 min) ──release──► null
```

### Invariantes

1. **I-A1** — una sola generación puede reservar la indicación de un portafolio.
2. **I-A2** — `usedRevision` nunca retrocede.
3. **I-A3** — `READY` del informe y consumo de la revisión ocurren en la misma transacción.
4. **I-A4** — una reserva de más de 10 minutos se libera y el informe que la tenía, si sigue `GENERATING`, pasa a `FAILED`.

I-A1 se apoya en un bloqueo pesimista sobre la fila del portafolio y en refrescar la guía dentro de la transacción. Es uno de los pocos puntos donde la concurrencia ya estaba resuelta de forma explícita.

### Estados ilegales

- Reserva vencida con el render aún en curso: `ready()` lanza `IllegalStateException` y la generación termina `FAILED`. Es el comportamiento buscado: mejor fallar que publicar un informe con una indicación que ya no corresponde.
- `claimedReportId` sin `claimedAt` produciría un NPE en la comprobación de vencimiento. No es alcanzable desde el código; se asume integridad de la fila.

---

## 6. Lote de importación

**Dónde**: `import_batch` y `portfolio_operation.import_batch_id`.

![Lote de importación](diagrams/importacion.png)

*[Abrir el diagrama interactivo](diagrams/importacion.html).*

```
(archivo) ──validar todo──► LOTE + OPERACIONES (una transacción) ──revertir──► (borrado)
                                   │
                                   └── editar/eliminar operaciones (auditado)
```

### Invariantes

1. **I-I1** — un lote y sus operaciones se guardan o se rechazan juntos; no hay importaciones parciales.
2. **I-I2** — el mismo archivo no se importa dos veces al mismo portafolio (`uq_import_batch_portfolio_file_hash`).
3. **I-I3** — toda operación pertenece a un lote existente (FK obligatoria).
4. **I-I4** — una operación manual crea su propio lote `MANUAL`; al eliminar la última operación, el lote desaparece.
5. **I-I5** — revertir un lote conserva la auditoría con la instantánea de lo eliminado.

### Estados ilegales alcanzables

- Doble carga simultánea: la comprobación de hash y el `INSERT` no son atómicos. La segunda petición choca con el índice único; desde el issue 30 se traduce a `409 ARCHIVO_DUPLICADO` en vez de 500. La prueba `PortfolioImportRaceTest` simula la comprobación perdida.
- `row_count` es el número de filas del momento de la importación; después de editar o eliminar operaciones no coincide con las filas actuales. La interfaz muestra el conteo real; se documenta como dato histórico.
- Revertir un lote mientras otra sesión edita una de sus operaciones: el borrado masivo no comprueba la versión de cada fila. Es una ventana estrecha; la auditoría conserva la instantánea.

---

## 7. Operación del libro

**Dónde**: `portfolio_operation`, `operation_audit`. `OperationManagementService`, `OperationRules`.

![Operación del libro](diagrams/operacion.png)

*[Abrir el diagrama interactivo](diagrams/operacion.html).*

```
(nueva) ──► ACTIVA ──► ACTUALIZADA* ──► ELIMINADA
                 \____________ auditoría (CREATED / UPDATED / DELETED) ____________/
```

### Invariantes duros (validados en la aplicación)

1. **I-O1** — la fecha no es futura (zona America/Bogota).
2. **I-O2** — el tipo determina los campos: compra, venta y dividendo exigen ticker y nombre; los cambios de divisa no llevan ticker; depósitos y retiros no llevan comisión.
3. **I-O3** — `total = cantidad × precio ± comisión` con tolerancia de 0,01, y el total no es negativo.
4. **I-O4** — moneda `COP` o `USD`; los cambios de divisa, depósitos y retiros solo en `COP`.
5. **I-O5** — divisa y precios con la escala máxima admitida (8 y 2 decimales).
6. **I-O6** — el formato del ticker es el de Yahoo Finance.

Estos invariantes se validan en **la capa de servicio**, no en la entidad. La base solo impone tipo, comisión no negativa, total no negativo y moneda. Cualquier camino futuro que construya un `PortfolioOperation` sin pasar por `OperationRules` puede violarlos.

### Invariantes blandos (se informan, no se bloquean)

1. **I-O7** — vender más de lo disponible deja la posición negativa; se marca `VENTA_SIN_POSICION` y la valoración queda incompleta.
2. **I-O8** — el saldo de efectivo en USD puede quedar negativo; se informa en la lista.
3. **I-O9** — un mismo ticker no debería tener operaciones en monedas distintas; se informa.

Son decisiones deliberadas: bloquear la venta impediría importar libros históricos que llegan desordenados o corregir errores hacia atrás. El costo es que la posición negativa es un estado representable y visible.

### Concurrencia

- **I-O10** — dos ediciones simultáneas no se pisan: `version` + `@Version`, y la segunda recibe `409 CAMBIO_CONCURRENTE` (27).
- Reenviar el formulario de creación dos veces crea dos operaciones distintas; no hay clave de idempotencia. Es una duplicación visible y corregible, no una corrupción.
- La auditoría se escribe en la misma transacción que el cambio: no hay cambio sin rastro. El campo `previous_data` refleja lo leído al inicio de la transacción, que ahora está serializado por la versión.

---

## 8. Sesión de WhatsApp Web (servicio Node)

**Dónde**: `whatsapp-service/src/whatsapp-gateway.js`.

![Sesión de WhatsApp Web](diagrams/whatsapp.png)

*[Abrir el diagrama interactivo](diagrams/whatsapp.html).*

```
STARTING ──qr──► QR_REQUIRED ──authenticated──► AUTHENTICATING ──ready──► READY
   │                                               │                      │
   ├──error──► FAILED                              └──auth_failure──► AUTH_FAILURE
   │                                                                      │
   └──────────── reset (solo si no hay envío/reinicio en curso) ◄─────────┘
                                              READY ──disconnected──► DISCONNECTED
```

### Invariantes

1. **I-W1** — `sendReport` solo envía si el estado está `READY`.
2. **I-W2** — reiniciar la sesión exige que no haya inicialización, reinicio ni envío en curso.
3. **I-W3** — los eventos de un cliente destruido no pisan el estado del cliente nuevo (contador `generation`).
4. **I-W4** — `reset` borra el perfil local y vuelve a `STARTING`.

### Comportamiento a tener presente

- `DISCONNECTED` y `AUTH_FAILURE` son terminales en la práctica: no hay reconexión automática; hay que reiniciar la sesión. La interfaz muestra el botón correspondiente.
- `sending` es un contador para bloquear el reinicio, no un mutex de envíos. Dos peticiones pueden enviar en paralelo; `whatsapp-web.js` serializa el envío. El estado `READY` puede quedar obsoleto si el navegador muere sin emitir `disconnected`; el siguiente envío falla y el backend lo registra como `FAILED`.

---

## 9. Máquinas menores

| Máquina | Estados | Invariante | Impuesto |
|---|---|---|---|
| Portafolio | activo, informe programado sí/no | nombre no vacío y ≤120; nombre único | parcial: la unicidad es comprobar-y-luego-insertar |
| Destinatario | activo / inactivo | teléfono único, 8–15 dígitos | igual: índice único, pero la comprobación previa no es atómica |
| Ícono de ticker | ausente / presente | PNG o JPEG, ≤1 MB, ≤2048×2048 | sí: validación antes de guardar |

---

## 10. Invariantes de negocio que la aplicación asume y no impone

Estos no son errores por sí mismos; son supuestos que conviene tener escritos porque una funcionalidad nueva puede romperlos en silencio.

1. **Un solo informe programado por semana y portafolio.** `generateScheduledIfMissing` busca uno `READY` y, si no, genera. La base no tiene índice único por periodo; el reclamo de la programación es la única protección.
2. **El informe es una foto del momento.** Editar operaciones después de generarlo no lo recalcula. Es intencional: el informe enviado no debe cambiar.
3. **La valoración usa el último precio ≤ fecha de corte.** No se usan precios posteriores; el corte es la fecha de valoración, no la de ejecución.
4. **Los precios históricos empiezan el 2024-01-19** (`MARKET_HISTORY_START`). Lo anterior se conserva pero no se completa.
5. **Las posiciones negativas y los saldos USD negativos son advertencias, no bloqueos.** Ver I-O7 a I-O9.
6. **Los informes `SCHEDULED` se generan para la última semana cerrada**, calculada con la zona de la programación. Un cambio de zona horaria puede repetir o saltar una semana.
7. **La entrega es "al menos una vez"**: ante una caída ambigua, se prefiere reintentar y posiblemente duplicar antes que perder el informe.
8. **El estado de la sesión de WhatsApp es de un solo proceso.** El contenedor Node no comparte sesión; dos réplicas pelearían por el mismo perfil.

---

## 11. Errores confirmados, impacto y estado

| # | Defecto | Cómo se alcanza | Impacto | Estado | Prueba |
|---|---|---|---|---|---|
| 1 | Cierre definitivo degradado a provisional | sincronización concurrente o con retraso | informe semanal marcado como provisional; valoración con precio intradía | corregido (25) | `MarketPriceFinalizationTest` |
| 2 | Informe `GENERATING`, entrega `PENDING` o programación `RUNNING` eternos | reinicio o caída del proceso | estado mentiroso; entrega que nunca se reintenta | corregido (24) | `InFlightStateRecoveryTest` |
| 3 | Doble reclamo de la programación | dos instancias durante un despliegue | informe y WhatsApp duplicados | corregido (26) | `ScheduleClaimConcurrencyTest` |
| 4 | Pérdida de una edición de operación | dos pestañas o personas | dato financiero pisado y auditoría engañosa | corregido (27) | `OperationConcurrencyTest` |
| 5 | Estados de informe contradictorios | cualquier camino que llame a los métodos fuera de orden | informe "listo" sin archivos, "fallido" enviado | corregido (28) | `PortfolioReportStateTest` |
| 6 | Entrega parcial duplicada al reintentar | falla un destinatario y se reintenta | WhatsApp repetido a quien ya lo recibió | corregido (29) | `PortfolioReportDeliveryTest` |
| 7 | Doble importación simultánea devuelve 500 | doble clic o dos pestañas | error genérico; los datos quedan bien | corregido (30) | `PortfolioImportRaceTest` |

Prioridad aplicada: primero integridad del dato financiero (1, 4, 5), luego efectos externos duplicados (3), luego estados mentirosos (2). Los dos últimos defectos (6 y 7) quedaron corregidos en el mismo ciclo.

## 12. Bolsillos y CDTs

**Dónde**: tabla `portfolio_pocket`, entidad `PortfolioPocket`, servicio `PortfolioPocketService`, página `Bolsillos` de la interfaz.

![Ciclo de vida de un bolsillo o CDT](diagrams/bolsillos.png)

*[Abrir el diagrama interactivo](diagrams/bolsillos.html).*

```
                   fecha >= inicio + plazo
   (nuevo) ──► ACTIVO ─────────────────────► VENCIDO
                 │                              │
                 │        cerrar                │ cerrar
                 └──────────────► CERRADO ◄─────┘
                                    │
                              terminal: no devenga
```

El estado no se guarda: se deriva de `start_date`, `term_days` y `closed_at`. Solo el cierre es una decisión persistida, de modo que un reinicio o un reloj que avanza no puede dejar el estado a medias.

### Transiciones

- **Crear → `ACTIVE`**: la fecha de inicio no puede estar en el futuro.
- **`ACTIVE` → `MATURED`**: automático al cumplirse `start_date + term_days`; el rendimiento se congela en el plazo.
- **`ACTIVE` o `MATURED` → `CLOSED`**: cierre explícito; a partir de ese día deja de devengar.
- **`CLOSED`**: terminal. No se edita, no se reabre. Se puede eliminar; un bolsillo con rendimiento debe cerrarse antes.

### Invariantes

1. **I-B1** — principal mayor que cero; tasa EA entre 0 y 1000 %; plazo entre 1 y 3650 días; inicio no futuro.
2. **I-B2** — rendimiento = `principal × ((1 + EA)^(días/365) − 1)`, con días recortados por el plazo y por el cierre.
3. **I-B3** — el principal **sigue siendo efectivo del portafolio**; solo el rendimiento se suma al valor y a los ingresos. Así los dólares comprados en junio no se cuentan dos veces.
4. **I-B4** — al cerrar, el rendimiento acumulado pasa de activo a efectivo **en la moneda del bolsillo** (USD a efectivo USD, COP a efectivo COP); el valor total no cambia ese día.
5. **I-B5** — un bolsillo en USD se convierte con la tasa USD/COP de la semana. Si falta, la valoración queda incompleta en vez de inventar un precio.
6. **I-B6** — `closed_at` no puede ser anterior al inicio y no se puede volver a escribir.
7. **I-B7** — la suma de principales de los bolsillos **abiertos** de una misma moneda no puede superar el efectivo disponible (incluidos los rendimientos ya liquidados en esa moneda); se valida contra el resumen actual.
8. **I-B8** — eliminar un bolsillo borra también su rendimiento: no queda ingreso huérfano ni reclasificación en efectivo. Es la vía para deshacer un alta equivocada; el informe se recalcula sin ese rendimiento. Si se quiere conservar el historial, se corrige con edición antes de cerrar en lugar de eliminar.

### Integración con la valoración y el informe

- El histórico semanal suma el rendimiento devengado a `dividends`, a `portfolioValue` (como activo mientras está abierto o como efectivo si ya se cerró) y lo expone en `pocketYield`.
- El informe usa ese valor para el rendimiento del periodo, la ganancia y el TWR. En la sección de dividendos aparece una entrada sintética **Bolsillos y CDTs** para que el detalle cuadre con el total.
- El resumen actual expone `pocketYield` y lo incluye en `dividends` y `portfolioValue`.
- Supuesto de la versión 1: un bolsillo tiene un único principal. Un aporte adicional se registra cerrando y creando otro, o editando el principal (lo que recalcula todo el histórico). No hay depósitos parciales con fecha propia.

### Pruebas

- `PortfolioPocketTest`: capitalización EA, tope del plazo, cierre, conversión USD y tasa faltante.
- `PortfolioPocketIntegrationTest`: crear, listar, cerrar y eliminar; fechas, tasas inválidas, principal mayor que el efectivo y borrado de un bolsillo cerrado con rendimiento.
- `PocketPortfolioIntegrationTest`: el rendimiento entra en el histórico semanal y en el resumen actual.

---

## 13. Pruebas añadidas

- `MarketPriceFinalizationTest`: definitivo no se degrada; provisional sí se confirma.
- `InFlightStateRecoveryTest`: reconciliación de informes, entregas y las dos programaciones.
- `ScheduleClaimConcurrencyTest`: cuatro hilos, exactamente un reclamo por programación.
- `OperationConcurrencyTest`: una instantánea vieja no puede guardar.
- `PortfolioReportStateTest`: transiciones ilegales en el dominio y restricciones en la base.

Ejecución local: `mvn test`. La prueba `PortfolioReportIntegrationTest#generatesAndDownloadsBothReportFormats` necesita Chromium/Playwright; en el contenedor de Maven sin esas librerías falla por entorno, no por lógica.

## 14. Diagramas

Los ocho diagramas se generaron con Archify (`lifecycle`) a partir de las transiciones de este documento. Los PNG son exportaciones del visor para lectura en línea; los HTML son la versión interactiva, con tema claro/oscuro, zoom y fuentes enlazadas al código del commit `69ebcce`.

- `docs/diagrams/informe.html` — generación del informe
- `docs/diagrams/entrega.html` — entrega y reintentos
- `docs/diagrams/programacion.html` — programación semanal
- `docs/diagrams/precio.html` — precio diario y cierre
- `docs/diagrams/ia.html` — reserva de la indicación
- `docs/diagrams/importacion.html` — lote de importación
- `docs/diagrams/operacion.html` — operación del libro
- `docs/diagrams/whatsapp.html` — sesión de WhatsApp Web
- `docs/diagrams/bolsillos.html` — ciclo de vida de un bolsillo o CDT

