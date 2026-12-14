# Análisis del incidente — reclamaciones-legacy, 11 y 12 de noviembre de 2026

## Resumen

El 11-nov a las 21:30 se desplegó reclamaciones-legacy 4.2.0. La versión agregó un "control del valor asegurado disponible por póliza" que, en **cada aviso**, traía a memoria **todas** las indemnizaciones aprobadas de la póliza. Para POL-F-7001 (11.400 taxis, 1.214.000 reclamaciones aprobadas) eso eran 1,2 millones de filas por solicitud.

El 12-nov, tras la granizada, el 64 % de los avisos de Bogotá eran de esa póliza. El heap se saturó, hubo pausas de GC de casi 3 s, un OutOfMemoryError y la E/S de la base de datos se multiplicó por 39. La latencia superó el corte de 6 s de los canales y sus reenvíos aumentaron la carga.

La regla además era errada (las pérdidas parciales no reducen el valor asegurado): rechazó 2.904 avisos válidos de POL-F-7001 con VALOR_ASEGURADO_AGOTADO. El rollback a 4.1.3 (17:10) normalizó el servicio con la misma carga.

Por separado se produjeron órdenes duplicadas en la PTA y datos personales en los logs, cada uno con su propia causa.

## Cronología (hora de Colombia)

| Hora | Evento | Evidencia (log) |
|---|---|---|
| 11-nov 16:42 | 4.1.3 (lote): POST /ordenes de TGW880 en T-BOG-031 sin respuesta tras 10 s; "se reintenta en el siguiente lote". | `WARN pta ... TGW880 taller=T-BOG-031` |
| 11-nov 16:52 | El lote vuelve a consultar talleres, elige T-BOG-044 (más cupo) y crea OT-2290431. La orden en T-BOG-031 sí había quedado creada → **duplicado** (INC-5524). | `INFO pta ... orden=OT-2290431 ... T-BOG-044` |
| 11-nov 21:30 | Despliegue 4.2.0: orden en línea dentro de la radicación; control del valor asegurado por póliza; log del cuerpo de la solicitud. | `INFO deploy 4.1.3 -> 4.2.0` |
| 11-nov 21:30 | 4 instancias, heap 1024 MB, pool 30, **idempotencia en memoria local**. | `INFO app instancias=r1..r4 ... idempotencia=memoria_local` |
| 12-nov 09:00 | Línea base sana: 15 rpm, p95 1100 ms, heap 44 %, E/S BD 40 MB/s. | `metricas rpm=15 ...` |
| 09:14 | Póliza individual: la consulta nueva devuelve 2 filas en 3 ms. | `sql dur_ms=3 filas=2 ... POL-A-0887` |
| 09:16 | POL-F-7001: **1.214.310 filas en 1450 ms** y el aviso se **rechaza** con VALOR_ASEGURADO_AGOTADO. La regla ya fallaba antes de la granizada. | `sql dur_ms=1450 filas=1214310` / `estado=RECHAZADO motivo=VALOR_ASEGURADO_AGOTADO` |
| 14:55 | Granizada en el norte y occidente de Bogotá. | `ops granizada` |
| 15:20 | Los canales abren el aviso por granizo; el 64 % de los avisos de Bogotá son de POL-F-7001. | `canal ... 64 %` |
| 15:30 | 96 rpm, p95 4100 ms, heap 88 %, GC p95 640 ms, E/S BD 420 MB/s, 5xx 2 %. PTA estable (840 ms). | `metricas` |
| 15:31 | La consulta de POL-F-7001 ya tarda 3920 ms. | `sql dur_ms=3920 filas=1214342` |
| 15:33 | Se registran en log documento, nombre y celular del conductor (Ley 1581). | `DEBUG http cuerpo ... "documento":"79884123"...` |
| 15:40 | Pausa completa de GC de 2870 ms en r1 (heap 97 %). El canal corta a los 6 s y reenvía la misma clave **a otra instancia (r3)**, que no la conoce. | `gc pausa completa` / `cliente cerró ... idem_key=c41a-2207` / `reenvío ... inst=r3` |
| 15:42 | OutOfMemoryError en r1; reinicio automático. | `ERROR OutOfMemoryError` |
| 15:45 | 231 rpm, p95 8800 ms, heap 97 %, GC 2600 ms, E/S BD 940 MB/s, **5xx 14 %**. | `metricas` |
| 15:48 | Escalado de 4 a 8 instancias y heap a 2048 MB. | `ops escalado` |
| 15:56 | La PTA responde 429 al pedir token: 8 instancias superan el límite de 2 solicitudes/s. | `pta POST /pta/v1/token 429 ... limite=2/s` |
| 15:58 | 284 rpm, p95 9700 ms, **CPU BD 74 %, E/S BD 1480 MB/s**, 5xx 21 %. La consulta tarda 8650 ms. | `metricas` / `sql dur_ms=8650` |
| 16:02 | INC-5520: TGX512 (POL-F-7001) rechazado por VALOR_ASEGURADO_AGOTADO **sin reclamaciones en 2026**. | `soporte ticket=INC-5520` |
| 16:05 | Conecta Talleres confirma la PTA normal (p95 780 ms de su lado). | `ops Conecta Talleres` |
| 16:09:12 | POST /ordenes de HZN634 (RDM000421907, T-BOG-012) → 503 tras 10 s; la orden quedó creada. | `WARN pta ... 503 ... RDM000421907` |
| 16:09:18 | El canal reenvía (idem_key 9be0-3310) a **r7**, que no conoce la clave: radica de nuevo con **otro número** (RDM000421912) y crea otra orden en T-BOG-019 → **duplicado**. | `reenvío ... inst=r7` / `orden=OT-2291877 ... RDM000421912 ... T-BOG-019` |
| 16:20 | INC-5524: HZN634 con órdenes en T-BOG-012 y T-BOG-019; TGW880 en T-BOG-031 y T-BOG-044. | `soporte ticket=INC-5524` |
| 16:31 | Se desactiva el log del cuerpo; se mantiene 4.2.0. | `ops se desactiva el log` |
| 16:45 | Peor punto: 296 rpm, p95 10200 ms, CPU BD 79 %, E/S BD 1560 MB/s, **5xx 26 %**. | `metricas` |
| 17:10 | Rollback a 4.1.3 en r1..r8. | `deploy rollback` |
| 17:11 | 4.1.3 consulta pérdida total por placa: 0 filas en 4 ms. | `sql dur_ms=4 filas=0 ... placa=TGX512` |
| 17:20 | **Con la misma carga** (271 rpm): p95 510 ms, heap 46 %, E/S BD 55 MB/s, 5xx 0 %. | `metricas` |
| 17:25 | Vuelta a 4 instancias y 1 GB; el lote de órdenes queda con 3.180 pendientes. | `ops escalado de 8 a 4` |
| 18:10 | Negocio confirma que las pérdidas parciales no reducen el valor asegurado; 4.2.0 rechazó 2.904 avisos de POL-F-7001. | `ops negocio confirma` |
| 18:30 | Mitigado con rollback. Pendientes: causa raíz, corrección, reproceso y anulación de duplicados. | `ops incidente mitigado` |

## Hipótesis descartadas

| # | Hipótesis | Por qué se descarta (evidencia) |
|---|---|---|
| H1 | La PTA estaba lenta o caída. | `pta_p95_ms` se mantiene en 820-860 ms todo el día (09:00 a 17:20) y Conecta confirma p95 de 780 ms (16:05). El 503 de las 16:09 es aislado. Tras el rollback, con la misma PTA, todo se normaliza. Sí **contribuyó**: la orden en línea suma ~0,8 s por aviso y los cortes de 10 s alargan la cola de latencia. |
| H2 | Falta de capacidad: demasiados avisos para 4 instancias. | A las 17:20, con 4.1.3, **271 rpm dan p95 de 510 ms y 0 % de errores**: la misma carga que a las 15:58 (284 rpm) daba p95 de 9700 ms. Escalar a 8 instancias (15:48) **empeoró** la base de datos (CPU 58 → 79 %, E/S 940 → 1560 MB/s), porque cada instancia ejecuta la misma consulta pesada. |
| H3 | Memoria insuficiente o mala configuración del GC. | Duplicar el heap a 2 GB (15:48) no evitó pausas de GC de 1900-2100 ms. Después del rollback la aplicación funciona con 1 GB (heap 46 %). El problema es el tamaño del resultado que se carga por solicitud, no el heap. |
| H4 | El log del cuerpo de la solicitud (DEBUG) generaba la carga. | Se desactivó a las 16:31 y a las 16:45 las métricas fueron las peores del día (5xx 26 %). No es la causa de la degradación, pero es un **incidente de privacidad** propio (ver Impacto). |
| H5 | Falta un índice en `reclamacion`. | Existe índice por `poliza_id` y la misma consulta tarda 3 ms con una póliza individual (09:14). El costo no está en encontrar las filas sino en **traer 1,2 millones** a la aplicación; ningún índice evita eso. |
| H6 | La granizada en sí (volumen extraordinario). | El volumen (≈ 300 rpm) está dentro de lo que el servicio debe soportar (requisito: 300 solicitudes/min con p95 ≤ 800 ms) y 4.1.3 lo soportó (17:20). La granizada solo **disparó** la falla al cambiar la mezcla hacia POL-F-7001. |

## Causa raíz

**El control "valor asegurado disponible por póliza" de 4.2.0**, que es incorrecto en negocio y en implementación:

1. **Regla de negocio errada.** Restaba de un valor asegurado de póliza las indemnizaciones aprobadas, incluidas las pérdidas parciales. Según las condiciones generales de 2026, las pérdidas parciales no reducen el valor asegurado, y en una flota cada vehículo tiene su propio valor. El único efecto de una pérdida es la **pérdida total**, que termina la cobertura de ese vehículo. Por eso se rechazaron 2.904 avisos válidos, incluso con poca carga (09:16) y para vehículos sin reclamaciones (TGX512).
2. **Implementación que crece con el tamaño de la póliza.** `SELECT indemnizacion FROM reclamacion WHERE poliza_id=? AND estado='APROBADO'` trae las filas a la aplicación para sumarlas, en cada aviso. Para POL-F-7001 son 1,2 millones de filas por solicitud.

**Por qué escaló (cadena de causas):**
- La granizada llevó la proporción de POL-F-7001 al 64 %. Cada uno de esos avisos cargaba 1,2 M de filas, lo que agotó el heap y produjo pausas completas de GC (2870 ms) y un OutOfMemoryError.
- La base de datos pasó de 40 a 1560 MB/s de E/S y la consulta, de 1450 a 8650 ms.
- La latencia superó los 6 s del canal, que reenvió. Con idempotencia en memoria local, el reenvío caía en otra instancia y se procesaba de nuevo, duplicando la carga.
- Escalar a 8 instancias duplicó las consultas pesadas contra la misma base de datos y superó el límite de la PTA (429).

**Factores contribuyentes:**
- **Idempotencia en memoria local** con 4-8 instancias sin afinidad: los reenvíos se reprocesan, en el caso de HZN634 con un número de reclamación nuevo.
- **Reintento de la orden sin verificar si ya existía**: en 4.2.0, en línea (HZN634); en 4.1.3, en el lote (TGW880, el 11-nov, **antes** del despliegue). El rollback no corrige este defecto.
- **Orden en línea** dentro de la radicación: la latencia y las fallas de la PTA pasan al aviso, y cada instancia pide tokens y órdenes por su cuenta.
- **Log del cuerpo** de la solicitud con datos personales.
- **Sin prueba de rendimiento con el volumen real** de una flota antes de desplegar, y sin prueba de la regla con los casos de negocio.

## Impacto

- **Asegurados:** 2.904 avisos de POL-F-7001 **rechazados indebidamente** (VALOR_ASEGURADO_AGOTADO) entre el 11-nov 21:30 y el 12-nov 17:10. Entre 15:30 y 17:10 hubo además errores 5xx del 2 % al 26 % y una p95 de hasta 10,2 s (por encima del corte de 6 s de los canales).
- **Talleres y costo:** órdenes duplicadas confirmadas para HZN634 y TGW880, que consumen cupo en dos talleres y crean riesgo de doble pago. Puede haber más: hubo cortes y 503 durante todo el pico. Tras el rollback, 3.180 órdenes quedaron pendientes en el lote de 4.1.3, lo que retrasa reparaciones.
- **Privacidad (Ley 1581 de 2012):** documento, nombre y celular de conductores escritos en los logs desde el 11-nov 21:30 hasta el 12-nov 16:31 (~19 h). Exige purgar los logs y sus copias, y evaluar el reporte a la Superintendencia de Industria y Comercio.
- **Duración:** degradación visible de ~1 h 50 min (15:20-17:10); efecto de la regla errada durante ~19 h 40 min.

## Cómo lo previene esta solución

| Causa | Cambio concreto | Dónde | Cómo se verifica |
|---|---|---|---|
| Regla del valor asegurado por póliza | No existe. La única restricción por siniestros previos es la **pérdida total del mismo vehículo** con ocurrencia anterior. | `dominio/Liquidador.java` | `LiquidadorTest.lasPerdidasParcialesAnterioresNoReducenNada`; `ReclamacionesApiTest.perdidaParcialDeFlotaSeApruebaYQuedaPendienteDeOrden` (caso INC-5520) |
| Consulta que crece con la póliza | Una consulta por **placa** con índice `(placa, tipo_perdida, estado)` que devuelve **1 fila** (`MIN(ocurrencia)`). Nada se agrega por póliza. | `ReclamacionRepository.primeraPerdidaTotalAprobada`, `V1__esquema_inicial.sql` | `PRUEBA-CARGA.md`: con 1.214.000 reclamaciones en la flota, 0,23 ms frente a 834 ms de la consulta de 4.2.0; p95 de 13 ms a 300/min |
| Bloquear la póliza en un pico | El bloqueo de la radicación es solo sobre la fila del **vehículo**. | `VehiculoRepository.bloquearPorPlaca` | D-05 |
| Orden en línea | Bandeja de salida: la radicación no llama a la PTA; un procesador asíncrono envía las órdenes. | `pta/ProcesadorOrdenes.java` | `IntegracionSimuladorPtaTest`; la carga se midió con la PTA simulada con latencia y errores reales |
| Idempotencia en memoria local | `idempotency_key` única en la base de datos (válida entre instancias y reinicios) + huella HMAC del cuerpo. | `ReclamacionService`, `V1`/`V2` | `ReclamacionesApiTest.Idempotencia`; 3 % de reenvíos en la prueba de carga |
| Orden duplicada tras 503 o corte | Número fijo por reclamación; marca `orden_verificar_pta` **antes** del POST; el siguiente intento consulta `GET /ordenes?numeroReclamacion` y adopta la existente; no se cambia de taller tras un resultado incierto. | `ProcesadorOrdenes.procesar` | `ProcesadorOrdenesTest.SinDuplicar`; `IntegracionSimuladorPtaTest.un503TrasCrearNoDuplicaLaOrden` y `unCortePorTiempoNoDuplicaLaOrden` |
| 429 de la PTA al escalar | Solo la instancia líder llama a la PTA, con un limitador de 1,8 solicitudes/s, independiente del número de instancias. | `BloqueoLider`, `LimitadorTasa` | `ProcesadorOrdenesTest.Lider` |
| Datos personales en logs | No se registra el cuerpo; los `toString` ocultan datos sensibles; datos cifrados en reposo; a la PTA solo va el celular. | `seguridad/`, DTOs, `PtaContrato` | `IntegracionSimuladorPtaTest` revisa que la salida no contenga celular, documento ni nombre |
| Sin prueba con volumen real | Prueba de carga con presupuesto (p95 ≤ 800 ms) sobre una flota con el volumen de POL-F-7001. | `carga/CargaRadicacionTest.java` | `.\mvnw.cmd test -Pcarga` |

## Acciones operativas pendientes (fuera del código)

1. **Reprocesar los 2.904 avisos rechazados.** Seleccionarlos por motivo y fecha y volver a liquidarlos con las reglas correctas. Se puede reutilizar el `Liquidador`.
2. **Anular las órdenes duplicadas.** Para cada reclamación del periodo, consultar en la PTA por número y por placa, conservar una orden y coordinar con Conecta Talleres la anulación de las demás (el contrato no tiene un endpoint para anular).
3. **Purgar los logs con datos personales** y evaluar el reporte a la SIC.
4. **Migrar las 3.180 órdenes pendientes** del lote a la bandeja de salida del nuevo servicio.
5. **Alertas:** p95 de POST /reclamaciones > 800 ms, tasa de rechazos por motivo fuera de lo normal, edad de la orden pendiente más antigua y 429 de la PTA.
