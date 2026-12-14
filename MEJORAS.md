# Oportunidades de mejora: arquitectura limpia y seguridad

Este análisis revisa el código entregado y propone mejoras. Cada oportunidad trae lo que hay hoy (con el archivo donde se ve), el problema, la propuesta y su prioridad. Ninguna mejora está implementada: son el siguiente paso, no defectos que impidan operar.

**Prioridad:** **Alta** = hacer antes de producción · **Media** = en los primeros meses · **Baja** = cuando haya un cambio en esa zona.
**Esfuerzo:** S = horas · M = 1-3 días · L = una semana o más.

---

## 1. Punto de partida

La arquitectura actual es **paquete por funcionalidad con un núcleo de dominio puro** (D-03):

```
reclamacion/   vehiculo/   poliza/   pta/        ← funcionalidad: controller, service, entity, repository
dominio/                                         ← reglas de negocio (Liquidador), sin base de datos ni HTTP
api/  config/  seguridad/                        ← transversales
```

**Lo que ya cumple con arquitectura limpia:**
- Las reglas de liquidación son una función pura (`DatosLiquidacion → Liquidacion`), probada sin Spring (`LiquidadorTest`, 29 pruebas).
- La PTA está detrás de un puerto (`PtaPuerto`) con un adaptador HTTP (`PtaClienteHttp`) y uno falso para pruebas (`PtaFalsa`).
- El tiempo se inyecta (`Clock`), lo que hace las reglas deterministas.
- Las respuestas HTTP usan DTO propios (`ReclamacionResponse`), nunca la entidad.

**Lo que aún no cumple:** el resto de dependencias apunta hacia la infraestructura (JPA, Spring). Las secciones 2 y 3 lo detallan.

---

## 2. Arquitectura limpia

| # | Hoy | Problema | Propuesta | Prioridad | Esfuerzo |
|---|---|---|---|---|---|
| A-01 | `Liquidador` tiene `@Component` y es el único archivo de `dominio/` que importa Spring (`dominio/Liquidador.java:6`). | El núcleo depende del framework. Es poco, pero rompe la regla "el dominio no conoce Spring". | Quitar `@Component` y declarar el bean en una clase de configuración (`config/DominioConfig`). El dominio queda sin imports de Spring. | Baja | S |
| A-02 | `Reclamacion`, `Vehiculo` y `Poliza` son a la vez entidades de negocio y entidades JPA (`@Entity`, `@Convert`, `@Version`). | El modelo de negocio está atado al esquema de base de datos: renombrar una columna toca el dominio, y las reglas de estado (`registrarOrdenCreada`, `reprogramarOrden`) viven junto a anotaciones de persistencia. | **Opción pragmática (recomendada):** mantenerlas así y prohibir lógica de negocio nueva fuera de métodos con intención. **Opción estricta:** modelo de dominio propio (`dominio/Reclamacion` como `record` o clase sin anotaciones) y un mapeador en la capa de persistencia. Se justifica solo si el dominio crece (p. ej. con la ampliación). | Baja | L |
| A-03 | Los servicios usan directamente los repositorios de Spring Data (`ReclamacionService`, `CoberturaService`, `OrdenesTx`). | Los casos de uso dependen de una tecnología concreta y no se pueden probar sin base de datos. | Introducir puertos de salida por caso de uso (`RepositorioReclamaciones` con `buscarPorClave`, `guardar`, `primeraPerdidaTotal`…), implementados por un adaptador JPA. Permite probar `ReclamacionService` con un repositorio en memoria. | Media | M |
| A-04 | `ReclamacionController` captura `DataIntegrityViolationException` (`ReclamacionController.java:36`) para resolver la carrera de dos reenvíos simultáneos. | Una excepción de la capa de datos sube hasta el controlador web. | Mover ese manejo al servicio (o a un adaptador) y que devuelva el resultado idempotente; el controlador solo traduce HTTP. | Media | S |
| A-05 | Los casos de uso son métodos de clases `*Service` que mezclan orquestación, transacciones y logs. | A medida que crezcan, un servicio acumula casos de uso sin relación. | Un caso de uso por clase: `RadicarReclamacion`, `ConsultarReclamacion`, `ConsultarCobertura`, `EnviarOrdenPendiente`. Encaja con la guía de la ampliación (`AmpliarReclamacion`). | Baja | M |
| A-06 | `PtaContrato` contiene a la vez los DTO del contrato HTTP y los códigos de error, y `ResultadoOrden` (el resultado de negocio) está en el mismo paquete. | El adaptador y el puerto comparten paquete; es fácil que `ProcesadorOrdenes` empiece a usar DTO HTTP. | Separar `pta/puerto` (`PtaPuerto`, `ResultadoOrden`, `FallaPta`) de `pta/http` (`PtaClienteHttp`, `PtaContrato`). | Baja | S |
| A-07 | Las reglas de dependencia solo están escritas en DECISIONES.md. | Nada impide que alguien importe un repositorio desde `dominio/` o un DTO HTTP desde `ProcesadorOrdenes`. | Prueba con **ArchUnit**: `dominio` no depende de `org.springframework` ni de `jakarta.persistence`; los controladores no usan repositorios; nadie fuera de `pta/http` usa `PtaContrato`. Convierte la arquitectura en una prueba que falla. | **Alta** | S |
| A-08 | El simulador de la PTA vive en el mismo artefacto que el servicio (`ptasimulador/`), activado por propiedad (D-23). | Código de pruebas viaja a producción (riesgo R-09). | Moverlo a `src/test` o a un módulo Maven aparte; el perfil `local` lo agrega como dependencia de desarrollo. | Media | M |
| A-09 | Los errores de negocio son excepciones (`SolicitudInvalidaException`, `IdempotenciaConflictoException`). | El flujo de negocio esperado (p. ej. "clave reutilizada con otro cuerpo") se modela como excepción. | Ya se usó un tipo sellado para la PTA (`ResultadoOrden`); aplicar lo mismo a la radicación (`ResultadoRadicacion`: `Nueva`, `Repetida`, `Conflicto`) y dejar las excepciones para fallas reales. | Baja | M |

### Estructura objetivo (si se aplican A-01, A-03, A-05, A-06)

```
reclamacion/
  dominio/        Reclamacion, Liquidador, reglas             ← sin Spring ni JPA
  aplicacion/     RadicarReclamacion, ConsultarReclamacion,   ← casos de uso
                  puertos: RepositorioReclamaciones, ...
  adaptadores/
    web/          ReclamacionController, DTO
    persistencia/ ReclamacionJpa, RepositorioReclamacionesJpa
pta/
  puerto/         PtaPuerto, ResultadoOrden
  http/           PtaClienteHttp, PtaContrato
```

**Recomendación:** no migrar todo de una vez. Empezar por A-07 (ArchUnit, protege lo que hay), luego A-04 y A-03 al implementar la ampliación. A-02 solo si el dominio crece lo suficiente para justificar el doble modelo.

---

## 3. Seguridad

### 3.1 Autenticación y autorización

| # | Hoy | Riesgo | Propuesta | Prioridad | Esfuerzo |
|---|---|---|---|---|---|
| S-01 | Token de canal estático y compartido, validado por un filtro propio (`TokenCanalFilter`), sin Spring Security. | Un token filtrado sirve para siempre y no identifica al canal; un filtro propio tiene más superficie de error. | **OAuth 2.0 client credentials** con un proveedor de identidad (tokens JWT de vida corta) y `spring-boot-starter-oauth2-resource-server`. Alternativa: mTLS entre canal y servicio. | **Alta** | M |
| S-02 | Cualquier token válido puede radicar, consultar cualquier reclamación y cualquier cobertura. | No hay autorización por canal ni por recurso: el canal de la app podría consultar reclamaciones radicadas por la línea. | Alcances (*scopes*) por operación (`reclamaciones:radicar`, `reclamaciones:leer`) y guardar el canal que radicó. | Media | M |
| S-03 | Los IDs de reclamación son UUID (no adivinables), pero `GET /vehiculos/{placa}/cobertura` acepta cualquier placa. | Enumerar placas revela qué vehículos están asegurados con Rodamar y su estado de cobertura. | Límite de solicitudes por canal (S-05) y auditoría de consultas; si negocio lo permite, exigir el número de póliza junto con la placa. | Media | S |

### 3.2 Protección de datos personales (Ley 1581)

| # | Hoy | Riesgo | Propuesta | Prioridad | Esfuerzo |
|---|---|---|---|---|---|
| S-04 | La clave AES llega por la variable `CIFRADO_CLAVE` y la clave HMAC de la huella **se deriva de la misma clave** con SHA-256 (`Cifrador.java:41`). | Una sola filtración compromete el cifrado y la integridad de la idempotencia; no hay rotación ni respaldo custodiado (R-03). | Claves en un **KMS/Vault** con cifrado por envoltura; dos claves independientes (cifrado y HMAC), o derivación con **HKDF** en lugar de SHA-256 concatenado; procedimiento de rotación a `v2:` con reescritura en lote. | **Alta** | M |
| S-05 | El servicio no tiene **límite de solicitudes**. | Un canal comprometido o con un error puede saturar el servicio (y, por la bandeja de salida, la cola de la PTA). | Límite por token/canal en la puerta de entrada (API gateway) o con Bucket4j; responder 429 con `Retry-After`. | **Alta** | S |
| S-06 | Los datos sensibles se cifran columna a columna; no se pueden buscar (p. ej. "todas las reclamaciones del conductor X"). | Si negocio pide esa búsqueda, la tentación será guardar el dato en claro. | Columna adicional con un **índice ciego** (HMAC del documento con una clave propia) para búsquedas exactas sin descifrar. | Baja | S |
| S-07 | No hay política de retención: los datos personales se guardan indefinidamente. | La Ley 1581 exige conservarlos solo mientras sean necesarios para la finalidad. | Definir con jurídica el plazo y un proceso que anonimice (borre documento, nombre y celular) las reclamaciones cerradas más antiguas. | Media | M |
| S-08 | No se registra **quién consultó** una reclamación con datos personales. | Ante una queja o un incidente no se puede reconstruir el acceso. | Log de auditoría (canal, operación, id del recurso, hora; **sin** los datos) separado del log de aplicación. | Media | S |
| S-09 | `orden_ultimo_error` guarda el motivo de la falla de la PTA en texto libre. | Si la PTA devolviera datos personales en un mensaje de error, quedarían en la base sin cifrar. | Guardar solo códigos controlados (`TIMEOUT`, `HTTP_503`, `TALLER_SIN_CUPO`…), nunca el cuerpo de la respuesta. | Baja | S |

### 3.3 Código y configuración

| # | Hoy | Riesgo | Propuesta | Prioridad | Esfuerzo |
|---|---|---|---|---|---|
| S-10 | La huella de la solicitud se compara con `String.equals` (`ReclamacionService.java:106`). | Comparación de un HMAC en tiempo no constante. El riesgo práctico es bajo (la huella no se devuelve), pero es una mala práctica. | `MessageDigest.isEqual`, como ya hace `TokenCanalFilter`. | Baja | S |
| S-11 | El simulador se activa con una propiedad y, si está activo, `/pta/**` queda sin token (`TokenCanalFilter.java:48`). | Activarlo por error en producción abre rutas sin autenticación y desvía las órdenes (R-09). | Fallar al arrancar si el simulador está activo y el perfil no es `local`/`test`; mejor aún, A-08. | **Alta** | S |
| S-12 | No hay análisis de dependencias ni de código en el ciclo de construcción. | Vulnerabilidades conocidas en librerías (CVE) pasarían sin aviso. | OWASP Dependency-Check o `mvn dependency:tree` + Dependabot/Renovate; SpotBugs con FindSecBugs; escaneo de secretos (gitleaks) en el repositorio. | **Alta** | S |
| S-13 | Las URL de la PTA son configurables; en local son `http://`. | Nada impide configurar `http://` en producción y enviar el celular y el token de la PTA en claro. | Validar al arrancar que `pta.url` sea `https://` fuera de `local`/`test`. | Media | S |
| S-14 | No se agregan encabezados de seguridad HTTP. | Es una API sin navegador, por lo que el impacto es bajo; los escáneres corporativos igual lo reportan. | `Cache-Control: no-store` en respuestas con datos de reclamaciones; `X-Content-Type-Options: nosniff`. Viene incluido al adoptar Spring Security (S-01). | Baja | S |
| S-15 | Los mensajes de error no repiten los valores recibidos y los 404 son genéricos (bien). Los `ProblemDetail` no tienen identificador de correlación. | Soporte no puede relacionar el error que ve el canal con el log. | Encabezado `X-Correlation-Id` (generado si no llega), propagado al MDC del log y al `ProblemDetail`. | Media | S |
| S-16 | El contenedor y el despliegue no están definidos. | Ejecutar como root o con la clave en una imagen son errores comunes. | Imagen mínima (distroless o `eclipse-temurin:21-jre`), usuario sin privilegios, secretos montados en tiempo de ejecución, sistema de archivos de solo lectura. | Media | S |

---

## 4. Hoja de ruta propuesta

| Etapa | Mejoras | Resultado |
|---|---|---|
| **1. Antes de producción** | S-01, S-04, S-05, S-11, S-12, A-07 | Identidad de los canales, claves gestionadas, protección contra saturación, simulador blindado, dependencias revisadas y la arquitectura vigilada por una prueba. |
| **2. Primer mes** | S-02, S-08, S-13, S-15, A-03, A-04, A-08 | Autorización por canal, auditoría y trazabilidad; casos de uso que se prueban sin base de datos; el simulador fuera del artefacto. |
| **3. Cuando haya cambios en la zona** | A-01, A-02, A-05, A-06, A-09, S-06, S-07, S-09, S-10, S-14, S-16 | Dominio sin framework y separación de capas completa, retención de datos. |

## 5. Relación con otros documentos

- **RIESGOS.md:** S-01 ↔ R-07, S-04 ↔ R-03, S-11 y A-08 ↔ R-09.
- **INCIDENTE.md:** S-08 y S-15 habrían acortado el diagnóstico; S-05 limita el efecto de los reenvíos masivos del canal.
- **GUIA-EXTENSION.md:** si se aplican A-03 y A-05 antes de la ampliación, la guía debe actualizarse para crear `AmpliarReclamacion` como caso de uso con su puerto.
