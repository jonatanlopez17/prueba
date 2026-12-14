# Registro de decisiones — DS-BE-20261118-z7l3
Inicio: <hora> · Fin de la Parte 1: <hora> · Fin: <hora>

## Supuestos
| # | Supuesto | Por qué lo asumí | Qué cambiaría si es falso |
|---|---|---|---|
| S-01 | Orden de las reglas: vigencia → pérdida total previa → clasificación y cobertura del plan → deducible. | Es el único orden coherente con las filas semilla: R-0004 y R-0006 no tienen tipo_perdida (se rechazan antes de clasificar) y R-0005 sí (se clasificó y luego el plan no la cubre). | Cambiaría el motivo de rechazo cuando aplican dos a la vez; se ajusta en `Liquidador.liquidar`. |
| S-02 | El plazo de aviso se cuenta en días calendario entre la fecha de ocurrencia y la fecha de aviso; es extemporáneo si pasan más de 3. Se marca también en avisos rechazados. | R-0002 (7 días → SI), R-0003 (2 días → NO) y R-0006 (rechazada, 5 días → SI). | Solo cambia `Liquidador.esExtemporaneo`. |
| S-03 | La vigencia y el plazo se evalúan en hora de Colombia. Si la ocurrencia llega con desplazamiento (p. ej. `Z`) se convierte; si llega sin él se asume hora de Colombia. | Los datos y logs están en hora de Colombia y la fecha de aviso es "la fecha en que el servicio recibe la solicitud". | Habría que guardar la ocurrencia como `TIMESTAMP WITH TIME ZONE`. |
| S-04 | Una ocurrencia futura respecto al momento del aviso es un cuerpo inválido (400). | Un aviso no puede reportar un hecho que no ha pasado; evita liquidar errores de captura. | Se quita la validación en `ReclamacionService.registrar`. |
| S-05 | Pérdida total previa: se rechaza solo si la nueva ocurrencia es **posterior** a la de la pérdida total. Un aviso tardío de un hecho anterior se liquida normalmente. | El glosario dice "ocurrencia posterior a la de la pérdida total". | Bastaría con comparar contra cualquier pérdida total existente. |
| S-06 | `coberturaTerminada` es verdadero si hay una pérdida total aprobada con ocurrencia en la fecha consultada o antes. No refleja la vigencia (para eso están `vigenciaDesde`/`vigenciaHasta`). | El contrato separa vigencia y terminación de cobertura. | Se agregaría la vigencia a la condición en `CoberturaService`. |
| S-07 | Redondeo de porcentajes al peso más cercano (mitad hacia arriba); el umbral de pérdida total es el techo del 75 %. | Los montos son enteros; todos los casos semilla dan exactos. | Solo cambia `Liquidador.diezPorCiento` y `umbralPerdidaTotal`. |
| S-08 | La tabla `poliza` guarda solo la vigencia actual (una fila por número de póliza). | Así vienen los datos; POL-F-7001 se renueva con el mismo número. | Avisos tardíos de una vigencia anterior requerirían una tabla `poliza_vigencia`. |
| S-09 | Las reclamaciones semilla reciben número RDM000000001..9; las nuevas usan una secuencia desde 1000. Su `estado_orden` es NO_APLICA cuando la regla lo determina y NULL en las pérdidas parciales aprobadas (no se sabe si tienen orden en la PTA). | Los datos históricos no traen esas columnas y no quise inventar órdenes. | Se cargarían los datos reales en la migración de datos. |
| S-10 | `descripcion` es opcional; `celularContacto` y `ciudad` son obligatorios en ambos amparos; `conductor` solo es obligatorio en DANOS. | El contrato solo marca como obligatorios por amparo a `valorReparacion` y `conductor`; el celular se necesita para la orden de la PTA. | Ajustar anotaciones de `SolicitudReclamacion`. |
| S-11 | En la orden, `valorAutorizado` = valor de la reparación y `deducibleCliente` = deducible aplicado. | El glosario: el taller cobra el deducible al asegurado y Rodamar paga la indemnización (reparación − deducible). | Cambia solo la construcción de `OrdenSolicitud` en `ProcesadorOrdenes`. |
| S-12 | El taller se busca con la ciudad de la ocurrencia (normalizada: "Bogotá" → "BOGOTA") y la marca del vehículo. | El vehículo se repara donde ocurrió el daño. | Usar `ciudad_circulacion` del vehículo. |
| S-13 | Las respuestas de lista de la PTA (`talleres`, `ordenes`) son arreglos JSON; los errores traen `{"codigo", "ordenId"}`; una orden listada trae `ordenId`, `numeroReclamacion`, `placa`, `codigoTaller`, `estado`. | El contrato nombra los campos pero no el sobre. | Ajustar los records de `PtaContrato`; la prueba de contrato lo detectaría. |
| S-14 | Un 409 `PLACA_CON_ORDEN_ABIERTA` cuya orden no tiene nuestro número es de otra reclamación del mismo vehículo: se prueba el siguiente taller. | La PTA no exige número único y el 409 es por placa y taller. | Mandarlo a revisión manual. |
| S-15 | Se crea una sola orden por reclamación aunque haya varios talleres; se elige el de más cupo (la PTA ya ordena así). | El contrato ordena por cupo de mayor a menor. | Agregar criterios (cercanía, calificación) en `ProcesadorOrdenes`. |
| S-16 | Las reclamaciones semilla con `estado_orden` NULL no se envían a la PTA. | Son históricas; no sabemos si ya tienen orden. | Un proceso de conciliación las consultaría por número. |

## Decisiones

### D-01 Java 21 + Spring Boot 4.2
- **Tema:** stack
- **Contexto:** Lenguaje y marco libres; el equipo pidió Java 21 y Spring Boot.
- **Alternativas consideradas:** Spring Boot 3.5 (más conocido, pero su soporte libre ya terminó a diciembre de 2026); Quarkus (arranque rápido, pero menos familiar para el equipo); Spring Boot 4.2 (versión vigente con soporte).
- **Decisión:** Spring Boot 4.2.0 con Java 21.
- **Por qué:** es la versión con soporte; un servicio nuevo no debería nacer sobre una versión sin parches de seguridad.
- **Consecuencias y trade-offs:** algunos paquetes de prueba cambiaron (p. ej. `org.springframework.boot.webmvc.test.autoconfigure`). Jackson 3.
- **Dónde se ve:** `pom.xml`.

### D-02 Maven Wrapper
- **Tema:** operación
- **Contexto:** "Todo debe correr localmente con un solo comando"; el Maven instalado en el equipo (3.3.9) no sirve para Boot 4.
- **Alternativas consideradas:** exigir Maven instalado (frágil); Gradle wrapper (equivalente, menos habitual en el equipo).
- **Decisión:** Maven Wrapper (`mvnw` / `mvnw.cmd`).
- **Por qué:** fija la versión de Maven y no depende de lo que tenga instalado quien revise.
- **Dónde se ve:** `mvnw.cmd`, `.mvn/wrapper`.

### D-03 Arquitectura por paquetes de dominio con un núcleo de reglas puro
- **Tema:** arquitectura
- **Contexto:** Las reglas de liquidación son lo más crítico y deben probarse con los casos semilla.
- **Alternativas consideradas:** arquitectura hexagonal completa (puertos y adaptadores: más archivos y ceremonia de la que pide un servicio de 3 endpoints); reglas dentro del servicio de Spring (mezcla reglas con base de datos y reloj, difícil de probar).
- **Decisión:** paquetes por concepto (`poliza`, `vehiculo`, `reclamacion`) y un `Liquidador` sin dependencias (recibe `DatosLiquidacion`, devuelve `Liquidacion`). El servicio hace la E/S; el liquidador decide.
- **Por qué:** cada regla se prueba en milisegundos sin Spring; el código queda fácil de recorrer.
- **Consecuencias y trade-offs:** las entidades JPA son el modelo de persistencia; no hay un modelo de dominio separado (deuda aceptable a este tamaño).
- **Dónde se ve:** `dominio/Liquidador.java`, `reclamacion/ReclamacionService.java`.

### D-04 La liquidación nunca consulta lo indemnizado en la póliza
- **Tema:** rendimiento / diseño
- **Contexto:** El incidente del 12-nov se originó en un control de "valor asegurado disponible por póliza" que sumaba 1,2 millones de filas de POL-F-7001 en cada aviso, y además es una regla errada (las pérdidas parciales no reducen el valor asegurado).
- **Alternativas consideradas:** mantener un acumulado por póliza (regla igualmente errada); sumar por vehículo (innecesario: una pérdida total ya termina la cobertura).
- **Decisión:** la única consulta de reglas sobre `reclamacion` es "primera pérdida total aprobada de esta placa" (`min(ocurrencia)`), con índice `(placa, tipo_perdida, estado)`.
- **Por qué:** es lo que pide el glosario y su costo no depende del tamaño de la póliza.
- **Dónde se ve:** `ReclamacionRepository.primeraPerdidaTotalAprobada`, `V1__esquema_inicial.sql`, prueba `lasPerdidasParcialesAnterioresNoReducenNada`.

### D-05 Bloqueo pesimista de la fila del vehículo (no de la póliza)
- **Tema:** datos
- **Contexto:** Con 4 instancias, dos avisos simultáneos del mismo vehículo podrían aprobar dos pérdidas totales.
- **Alternativas consideradas:** sin bloqueo (riesgo de doble pérdida total); bloqueo optimista con versión en vehículo (obliga a reintentar); bloquear la póliza (serializaría los 11.400 taxis de POL-F-7001 en un pico).
- **Decisión:** `SELECT ... FOR UPDATE` solo sobre `vehiculo` dentro de la transacción de radicación; la póliza se lee sin bloqueo.
- **Por qué:** la contención es por vehículo, que casi nunca tiene dos avisos a la vez.
- **Dónde se ve:** `VehiculoRepository.bloquearPorPlaca`.

### D-06 Idempotencia persistida en la base de datos
- **Tema:** patrón
- **Contexto:** Los canales cortan a los 6 s y reenvían con el mismo Idempotency-Key; hay 4 instancias sin afinidad que pueden reiniciarse. En 4.2.0 la idempotencia era en memoria local (log 21:30:58).
- **Alternativas consideradas:** memoria local (falla entre instancias y en reinicios); Redis (otra pieza de infraestructura); restricción única en la base de datos.
- **Decisión:** columna `idempotency_key` con restricción única en `reclamacion`. Se busca antes de liquidar; si dos instancias insertan a la vez, la restricción deja pasar una y la otra devuelve la ganadora. El reenvío responde 201 con el mismo cuerpo y `Idempotent-Replayed: true`. Encabezado obligatorio y UUID (400 si no).
- **Por qué:** misma transacción que la reclamación: no hay estado intermedio.
- **Consecuencias y trade-offs:** ver D-20 para la verificación del cuerpo en los reenvíos.
- **Dónde se ve:** `ReclamacionService.registrar`, `ReclamacionController.radicar`, prueba `Idempotencia`.

### D-07 Base de datos: H2 (modo PostgreSQL) en local y Flyway
- **Tema:** datos
- **Contexto:** Base relacional y "un solo comando".
- **Alternativas consideradas:** PostgreSQL con Docker Compose (más fiel a producción, pero exige Docker para correr las pruebas); H2 en memoria.
- **Decisión:** H2 en memoria en modo PostgreSQL; esquema versionado con Flyway en SQL compatible con PostgreSQL; `ddl-auto: validate`.
- **Por qué:** cero dependencias para correr y probar; Flyway evita que Hibernate genere el esquema.
- **Consecuencias y trade-offs:** H2 no es PostgreSQL (p. ej. índices parciales, planes de ejecución). Pendiente: pruebas con Testcontainers/PostgreSQL.
- **Dónde se ve:** `application.yml`, `db/migration`.

### D-08 Datos semilla fuera de las migraciones de producción
- **Tema:** datos
- **Contexto:** Hay que cargar las filas de la sección 4.1, pero no deben llegar a producción.
- **Alternativas consideradas:** incluirlas en la migración V1 (contaminarían producción); `data.sql` (corre fuera de Flyway).
- **Decisión:** `db/seed/V1_1__datos_semilla.sql`, incluido solo en los perfiles `local` y `test`.
- **Dónde se ve:** `application-local.yml`, `src/test/resources/application-test.yml`.

### D-09 Montos como enteros `long` y comparaciones exactas
- **Tema:** diseño
- **Contexto:** Pesos enteros; el umbral del 75 % no debe tener errores de punto flotante.
- **Alternativas consideradas:** `double` (errores de redondeo); `BigDecimal` (correcto pero verboso para enteros).
- **Decisión:** `long` con `Math.multiplyExact`; pérdida total si `reparación × 4 ≥ comercial × 3`.
- **Dónde se ve:** `Liquidador.clasificar`, prueba `umbralDel75PorCientoEsInclusivo`.

### D-10 Reloj inyectable en hora de Colombia
- **Tema:** diseño
- **Contexto:** La fecha de aviso decide el plazo de aviso; las instancias pueden estar en UTC.
- **Alternativas consideradas:** `LocalDate.now()` (depende de la zona del servidor y no se puede probar).
- **Decisión:** bean `Clock` con zona `America/Bogota`; las pruebas lo reemplazan por uno fijo.
- **Dónde se ve:** `config/RelojConfig.java`, `ReclamacionesApiTest.RelojFijo`.

### D-11 Autenticación con token de canal en un filtro propio
- **Tema:** seguridad
- **Contexto:** Todos los endpoints exigen el token de servicio del canal; no se espera integrar proveedores de autenticación.
- **Alternativas consideradas:** Spring Security con un `AuthenticationProvider` (más configuración para un único esquema de token); JWT (no hay emisor definido).
- **Decisión:** `OncePerRequestFilter` que compara el token `Bearer` con los de `CANAL_TOKENS` usando resúmenes SHA-256 y `MessageDigest.isEqual` (tiempo constante). El servicio no arranca sin tokens. `/actuator/health` queda abierto para el balanceador.
- **Consecuencias y trade-offs:** si se necesitan roles o más esquemas, migrar a Spring Security.
- **Dónde se ve:** `config/TokenCanalFilter.java`, `config/CanalProperties.java`.

### D-12 Minimizar datos personales en respuestas, errores y logs
- **Tema:** seguridad
- **Contexto:** Ley 1581: documento y nombre del conductor, documento del propietario y celular. 4.2.0 los escribía en el log (15:33:40).
- **Alternativas consideradas:** devolverlos enmascarados (los canales no los necesitan); no persistir el conductor (el área de indemnizaciones lo puede necesitar).
- **Decisión:** las respuestas no incluyen conductor, celular ni documento del propietario; los errores de validación no devuelven el valor rechazado; no se registra el cuerpo de la solicitud; los `toString` de entidades y DTO no incluyen esos campos. Columnas dimensionadas (512) para guardarlos cifrados en la Parte 2.
- **Dónde se ve:** `ReclamacionResponse`, `ManejadorErrores`, pruebas que verifican que el cuerpo no contiene esos valores.

### D-13 Identificadores: UUID para `id`, secuencia para `numeroReclamacion`
- **Tema:** diseño
- **Contexto:** `id` se expone en `GET /reclamaciones/{id}`; el número de negocio debe ser `RDM` + 9 dígitos (exigencia de la PTA).
- **Alternativas consideradas:** `id` secuencial (enumerable: cualquiera con token recorre todas las reclamaciones); un solo identificador para ambos.
- **Decisión:** `id` UUID aleatorio; `numeroReclamacion` desde la secuencia `seq_numero_reclamacion` con formato `RDM%09d` y CHECK en la base.
- **Dónde se ve:** `Reclamacion.nueva`, `ReclamacionService.formatearNumero`.

### D-14 Pruebas: unitarias del liquidador + pruebas de API con MockMvc
- **Tema:** pruebas
- **Contexto:** Usar los casos semilla en las pruebas de cada regla y probar los 3 endpoints.
- **Alternativas consideradas:** solo pruebas de extremo a extremo (lentas, fallas difíciles de localizar); solo unitarias (no prueban validación, 401/404 ni SQL).
- **Decisión:** `LiquidadorTest` parametrizado con R-0001..R-0009 más casos límite; `ReclamacionesApiTest` con `@SpringBootTest` + MockMvc + H2, transaccional (cada prueba revierte).
- **Dónde se ve:** `src/test/java`.

### D-15 Lo que decidí no hacer en la Parte 1
- **Tema:** proceso
- Integración con la PTA, cifrado en reposo y verificación del cuerpo en reenvíos idempotentes: quedaron para la Parte 2 (D-16 a D-24).
- No usé Lombok ni MapStruct: menos magia que defender, y son pocas clases.
- No agregué endpoints, paginación ni consultas extra a las del contrato.

### D-16 Orden a la PTA asíncrona con bandeja de salida (outbox), no dentro de la radicación
- **Tema:** arquitectura
- **Contexto:** El canal corta a los 6 s; POST /reclamaciones debe tener p95 ≤ 800 ms a 300 avisos/min. La PTA tiene p50 de 700 ms y p99 de 11 s, y un límite de 2 solicitudes/s. La versión 4.2.0 movió la orden "en línea dentro de la radicación" (log 21:30:12) y eso contribuyó al incidente.
- **Alternativas consideradas:** llamada en línea (la latencia de la PTA pasa al cliente y con 2/s no alcanza para 300/min); cola de mensajes (Kafka/RabbitMQ: otra pieza de infraestructura y el problema de publicar y guardar en la misma transacción); bandeja de salida en la misma tabla.
- **Decisión:** la radicación guarda `estadoOrden = PENDIENTE` en la misma transacción; un procesador planificado envía las órdenes. Las columnas `orden_*` de `reclamacion` son la bandeja de salida.
- **Por qué:** consistencia sin transacciones distribuidas (la reclamación y "falta crear la orden" se guardan juntas) y la radicación no depende de la PTA.
- **Consecuencias y trade-offs:** la orden no existe al responder el POST: el canal consulta GET /reclamaciones/{id}. Con 2 solicitudes/s y ~1-2 llamadas por orden caben 60-120 órdenes/min; en un pico de 300 avisos/min se forma una cola que se drena después (lo registro en RIESGOS.md).
- **Dónde se ve:** `ProcesadorOrdenes`, `OrdenesTx`, `V2__ordenes_pta_e_idempotencia.sql`.

### D-17 Una sola instancia habla con la PTA (bloqueo de líder en la base de datos)
- **Tema:** patrón
- **Contexto:** 4 instancias sin afinidad, límite de 2 solicitudes/s sumando todas. En el incidente, al escalar a 8 instancias, la PTA respondió 429 (log 15:56:20).
- **Alternativas consideradas:** limitador distribuido con Redis (otra infraestructura); repartir 0,5/s fijo por instancia (desperdicia capacidad si una cae y se rompe al escalar); ShedLock (librería externa que hace lo mismo); bloqueo propio con vencimiento.
- **Decisión:** tabla `bloqueo_tarea` con un UPDATE condicionado atómico (`hasta < ahora OR dueno = yo`); vigencia de 120 s que se renueva antes de cada orden. Solo la líder procesa y ella aplica el límite localmente.
- **Por qué:** el límite global queda garantizado sin infraestructura nueva y sigue valiendo si se escala.
- **Consecuencias y trade-offs:** si la líder muere, hay hasta 120 s sin envíos. Si una pausa de GC larga hace vencer el bloqueo, dos instancias podrían enviar a la vez durante segundos; lo mitiga la verificación por número (D-18).
- **Dónde se ve:** `BloqueoLider`, pruebas `Lider`.

### D-18 Cómo no duplicar órdenes: marcar antes de enviar y consultar por número antes de reintentar
- **Tema:** patrón
- **Contexto:** La PTA no exige número único y "un 503 o un corte por tiempo pueden ocurrir después de que la orden quedó creada". Así se duplicaron HZN634 (503 y luego otro taller) y TGW880 (corte y reintento en lote en otro taller).
- **Alternativas consideradas:** reintentar a ciegas (duplica); no reintentar nunca (deja órdenes sin crear); consultar siempre antes de crear (gasta una llamada del límite en cada orden).
- **Decisión:** (1) el número de reclamación es fijo por reclamación; (2) antes de cada POST se guarda `orden_verificar_pta = true`; (3) si está marcada, el intento empieza con `GET /ordenes?numeroReclamacion` y adopta la orden si existe en cualquier taller; (4) tras un resultado incierto no se prueba otro taller en el mismo intento.
- **Por qué:** cubre los dos casos del incidente y la caída de la instancia entre el POST y el guardado, y solo gasta la consulta extra cuando hubo un envío previo.
- **Consecuencias y trade-offs:** la consulta solo cubre 90 días (suficiente para reintentos de minutos u horas).
- **Dónde se ve:** `ProcesadorOrdenes.procesar`, pruebas `SinDuplicar` e `IntegracionSimuladorPtaTest`.

### D-19 Clasificación de respuestas y política de reintentos
- **Tema:** diseño
- **Contexto:** Cada respuesta de la PTA exige una reacción distinta.
- **Alternativas consideradas:** reintentar todo igual (gasta intentos en mantenimiento y en 429); Resilience4j (Retry/CircuitBreaker: sirve para reintentos en memoria, pero aquí el reintento debe sobrevivir reinicios y vivir en la base de datos).
- **Decisión:** `ResultadoOrden` como interfaz sellada: Creada; PlacaConOrdenAbierta (se verifica si es propia); Rechazada (sin cupo o marca → siguiente taller; VALOR_INVALIDO → revisión manual); NoProcesada (429 y mantenimiento: se reprograma sin gastar intentos y se pausa el lote); Incierta (corte, 5xx: espera exponencial 30 s × 2^n con tope de 30 min). 8 intentos → REVISION_MANUAL. Si la PTA no está disponible se pausa el lote para no gastar intentos de todas las pendientes (un "cortacircuitos" simple).
- **Por qué:** el estado de reintento queda en la base de datos y sobrevive reinicios; el `switch` sobre el tipo sellado obliga a tratar todos los casos.
- **Dónde se ve:** `ResultadoOrden`, `PtaClienteHttp.clasificarOrden`, `ProcesadorOrdenes.manejarFalla`.

### D-20 Idempotencia: huella HMAC del cuerpo
- **Tema:** seguridad / patrón
- **Contexto:** Un canal con un error podría reutilizar una clave con otro aviso; devolver la reclamación anterior sería devolver datos de otro siniestro.
- **Alternativas consideradas:** ignorar el cuerpo (riesgo anterior); guardar el cuerpo completo (datos personales en claro); SHA-256 simple (un documento de pocas cifras se adivina probando valores).
- **Decisión:** HMAC-SHA256 de los campos canónicos con una clave derivada de `CIFRADO_CLAVE`, en `solicitud_hash`. Misma clave y huella distinta → 422.
- **Dónde se ve:** `HuellaSolicitud`, `ReclamacionService.buscarPorIdempotencia`, prueba `laMismaClaveConOtroCuerpoResponde422`.

### D-21 Cifrado de datos personales en reposo con AES-256-GCM en la aplicación
- **Tema:** seguridad
- **Contexto:** Ley 1581: celular, documento y nombre del conductor, documento del propietario.
- **Alternativas consideradas:** cifrado del disco o TDE de la base (no protege de quien consulta la base o de un respaldo exportado); `pgcrypto` (la clave viaja en las consultas y ata a PostgreSQL); cifrado en la aplicación con un `AttributeConverter`.
- **Decisión:** `CifradoConverter` (JPA) con AES-256-GCM, IV aleatorio por valor y formato `v1:` + Base64. Clave desde `CIFRADO_CLAVE`.
- **Por qué:** transparente para el código, autentica (detecta alteraciones) y el prefijo de versión permite rotar la clave.
- **Consecuencias y trade-offs:** no se puede buscar ni indexar por esos campos (hoy no hace falta). La clave en variable de entorno es un riesgo frente a un KMS (RIESGOS.md). Los datos semilla de `vehiculo` van cifrados con la clave de desarrollo.
- **Dónde se ve:** `seguridad/Cifrador`, `seguridad/CifradoConverter`, pruebas `DatosSensibles`.

### D-22 Minimización hacia la PTA y en logs
- **Tema:** seguridad
- **Contexto:** "no pueden quedar en logs ni enviarse a sistemas que no los necesiten". La 4.2.0 registraba el cuerpo (log 15:33:40).
- **Decisión:** a la PTA solo va el celular (el taller lo necesita y el contrato lo exige); nunca los datos del conductor. Los logs del cliente y del procesador solo llevan número, placa, taller, resultado y duración. Los `toString` de los records del contrato no muestran el celular ni el secreto. La prueba de contrato en modo STRICT falla si se agrega un campo.
- **Dónde se ve:** `PtaContrato.OrdenSolicitud`, `PtaContratoTest`, prueba de logs en `IntegracionSimuladorPtaTest`.

### D-23 Simulador de la PTA dentro del mismo proceso
- **Tema:** operación / pruebas
- **Contexto:** Simular la PTA con latencia, errores, cupos, límite y mantenimiento configurables, y que todo corra con un solo comando.
- **Alternativas consideradas:** WireMock (respuestas fijas: no modela cupos que bajan ni el 503 después de crear); un segundo servicio (dos procesos que arrancar); controlador activado por propiedad en el mismo proceso.
- **Decisión:** paquete `ptasimulador` que solo existe con `pta-simulador.habilitado=true`; el cliente lo llama por HTTP real (`PTA_URL`), como haría con la PTA real. El filtro de token de canal excluye `/pta/` solo si el simulador está activo.
- **Consecuencias y trade-offs:** comparte JVM con el servicio en local (su latencia ocupa hilos de Tomcat); en producción no se carga.
- **Dónde se ve:** `ptasimulador/`, `application-local.yml`.

### D-24 Prueba de contrato con MockRestServiceServer en modo estricto
- **Tema:** pruebas
- **Contexto:** "verificar las llamadas de tu servicio contra el contrato de la PTA".
- **Alternativas consideradas:** Pact (estándar para contratos guiados por el consumidor, pero exige un broker y que el proveedor verifique; Conecta Talleres no participa); Spring Cloud Contract (más configuración); MockRestServiceServer.
- **Decisión:** `PtaContratoTest` verifica ruta, método, encabezados, parámetros y cuerpo exacto (`JsonCompareMode.STRICT`) de cada llamada del cliente real, y la interpretación de cada respuesta del contrato. Además, `IntegracionSimuladorPtaTest` ejercita el mismo cliente contra el simulador por HTTP.
- **Consecuencias y trade-offs:** el contrato está escrito por nosotros a partir de la sección 4.2: si la PTA real difiere, la prueba no lo detecta (se mitigaría con un entorno de pruebas de Conecta Talleres).
- **Dónde se ve:** `src/test/java/.../pta/PtaContratoTest.java`.

### D-25 Tiempos de espera del cliente HTTP
- **Tema:** rendimiento
- **Decisión:** conexión 2 s y lectura 15 s. Como el envío es asíncrono, esperar más que el p99 (11 s) reduce los resultados inciertos sin afectar al canal. Cliente JDK `HttpClient` vía `RestClient`.
- **Dónde se ve:** `PtaConfig`, `application.yml`.

### D-26 Prueba de carga en Java (JUnit) con el volumen real de la flota
- **Tema:** pruebas / rendimiento
- **Contexto:** Medir POST /reclamaciones contra el requisito (p95 ≤ 800 ms con 300 solicitudes/min) y demostrar que el escenario del incidente ya no degrada el servicio.
- **Alternativas consideradas:** k6 o Gatling (estándar, pero exigen instalar otra herramienta y no estaban en el equipo); JMeter (pesado); una prueba en Java con `HttpClient` e hilos virtuales, ejecutable con Maven.
- **Decisión:** `CargaRadicacionTest` (etiqueta `carga`, perfil Maven `-Pcarga`, fuera de `mvnw test`). Carga 11.400 vehículos y 1.214.000 reclamaciones aprobadas en una flota. Usa un modelo abierto a tasa fija (300/min y 600/min), corte de 6 s como los canales, 3 % de reenvíos, la PTA simulada con latencia y errores y el procesador encendido. Falla si la p95 a 300/min supera 800 ms. También mide la consulta de 4.2.0 frente a la nuestra sobre los mismos datos.
- **Por qué:** se ejecuta con el mismo comando y JDK, sin instalar nada, y reproduce las condiciones del incidente.
- **Consecuencias y trade-offs:** cliente y servidor comparten equipo, la base es H2 y hay una sola instancia (R-14). Resultado en `PRUEBA-CARGA.md`: p95 de 13 ms a 300/min; 834 ms (4.2.0) frente a 0,23 ms (nuestra consulta).
- **Dónde se ve:** `src/test/java/.../carga/CargaRadicacionTest.java`, `PRUEBA-CARGA.md`, perfil `carga` en `pom.xml`.

### D-27 Guía de extensión con reglas decididas y casos de prueba
- **Tema:** proceso
- **Contexto:** Un desarrollador junior debe agregar `POST /reclamaciones/{id}/ampliacion` sin ayuda.
- **Alternativas consideradas:** una guía genérica de "cómo agregar un endpoint" (deja las decisiones de negocio al junior); implementarlo (el enunciado pide no hacerlo).
- **Decisión:** la guía fija las reglas A-1 a A-11, incluida la de no reclasificar automáticamente a pérdida total y no llamar a la PTA. Trae casos de ejemplo con los datos semilla, el contrato, esqueletos de código que siguen los patrones existentes, una lista de verificación y errores comunes.
- **Dónde se ve:** `GUIA-EXTENSION.md`.

## Qué probé, qué no y por qué

**Probado (automático, `.\mvnw.cmd test`, 97 pruebas):**
- Cada regla de liquidación con las 9 filas semilla y los casos límite (`LiquidadorTest`).
- Los 3 endpoints: 201, 400, 401, 404, 422, idempotencia, datos personales ausentes de las respuestas y cifrados en la base de datos (`ReclamacionesApiTest`).
- El contrato con la PTA, en modo estricto, para cada llamada y cada respuesta (`PtaContratoTest`).
- La resiliencia del envío de órdenes: 503 o caída tras crear, corte por tiempo, 409, falta de cupo, mantenimiento, 429, espera exponencial, reintentos agotados y bloqueo de líder (`ProcesadorOrdenesTest`, `IntegracionSimuladorPtaTest`).
- Que los logs no contienen celular, documento ni nombre.

**Probado (no funcional, `.\mvnw.cmd test -Pcarga`):** p95 de POST /reclamaciones a 300 y 600 avisos/min con el volumen de POL-F-7001 (`PRUEBA-CARGA.md`).

**Probado a mano:** arranque con `.\mvnw.cmd spring-boot:run`, radicación real y orden creada por el procesador contra el simulador.

**No probado, y por qué:**
- PostgreSQL real (bloqueos, planes, rendimiento): no hay Docker/Testcontainers en el alcance; el SQL es compatible y está en R-04.
- Varias instancias reales detrás de un balanceador: el bloqueo de líder se probó con dos instancias simuladas sobre la misma base de datos, no con procesos separados.
- La PTA real: solo existe el contrato escrito; lo cubre la prueba de contrato (R-05).
- Carga desde otro equipo y de larga duración (horas): la medición es corta y en el mismo equipo (R-14).
- Rotación de la clave de cifrado: el formato la permite (`v1:`), pero no hay procedimiento implementado (R-03).

## Lo que dejé fuera y por qué
- Pact con broker: el proveedor externo no participa (D-24).
- Gestor de secretos (Vault/KMS): fuera del alcance local; las claves se leen de variables de entorno, como pide el enunciado.
- Conciliación de las reclamaciones históricas sin estado de orden (S-16) y anulación de las órdenes duplicadas del incidente: son tareas operativas.

## Si tuviera más tiempo
- Pruebas contra PostgreSQL real con Testcontainers (incluido el bloqueo de líder y `SELECT ... FOR UPDATE`).
- Tabla `poliza_vigencia` para renovaciones (S-08).
- Métricas (Micrometer): órdenes pendientes, edad de la más antigua, resultados por tipo; alerta si la cola crece.
- Endpoint o tarea para reprocesar órdenes en REVISION_MANUAL.
