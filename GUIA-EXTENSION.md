# Guía para agregar `POST /reclamaciones/{id}/ampliacion`

Esta guía es para quien agregue el endpoint con el que el taller pide **ampliar el valor de la reparación por daños ocultos** que encontró al desarmar el vehículo. Sigue los pasos en orden. Cada paso dice qué archivo crear o tocar, qué escribir y cómo comprobarlo.

> Antes de empezar: corre `.\mvnw.cmd test` y comprueba que todo pasa (ver README). Si algo ya falla antes de tu cambio, no sigas: avisa.

---

## 1. Cómo está organizado el servicio (lo mínimo que necesitas)

| Paquete | Para qué | Archivos que vas a tocar |
|---|---|---|
| `dominio/` | Reglas de negocio **puras**: sin base de datos, sin Spring, sin reloj. Se prueban con JUnit simple. | `Liquidador.java` |
| `reclamacion/` | Entidad, repositorio, servicio y controlador de reclamaciones. | `Reclamacion.java`, nuevo `Ampliacion*.java` |
| `api/` | Traduce excepciones a respuestas HTTP (`ProblemDetail`). | `ManejadorErrores.java` |
| `src/main/resources/db/migration` | Esquema con Flyway. **Nunca edites un archivo `V*` existente**: crea uno nuevo. | nuevo `V3__ampliaciones.sql` |

El patrón que debes copiar es el de `POST /reclamaciones`:

```
Controller  →  valida el cuerpo (@Valid) y el Idempotency-Key
Service     →  @Transactional: lee y bloquea lo necesario, llama al dominio, guarda
Liquidador  →  decide (función pura): recibe datos, devuelve un record con el resultado
```

Mira `ReclamacionController.radicar` y `ReclamacionService.registrar` antes de escribir código: tu endpoint será casi igual.

---

## 2. Reglas de negocio (decididas; no las cambies sin hablar con negocio)

| # | Regla | Si no se cumple |
|---|---|---|
| A-1 | La reclamación existe. | 404 |
| A-2 | Está `APROBADO`, con `tipoPerdida = PARCIAL` y `estadoOrden = CREADA` (el vehículo ya está en el taller). | 409, `codigo = AMPLIACION_NO_APLICA` |
| A-3 | `codigoTaller` y `ordenId` del cuerpo coinciden con los de la reclamación (solo el taller que tiene la orden puede pedir ampliación). | 409, `codigo = TALLER_NO_CORRESPONDE` |
| A-4 | `valorAdicional` es un entero > 0. `descripcion` es obligatoria, de hasta 500 caracteres. | 400 |
| A-5 | **Nuevo valor** = `valorReparacion` actual + `valorAdicional` (usa `Math.addExact`). | — |
| A-6 | Si el nuevo valor es **≥ 75 % del valor comercial** (usa `Liquidador.clasificar`), deja de ser pérdida parcial: **no se modifica la reclamación**. La ampliación queda en `REQUIERE_REVISION` para que indemnizaciones decida. | 201 con `estado = REQUIERE_REVISION` |
| A-7 | Si no, la ampliación queda `APROBADA` y la reclamación se **reliquida** con las mismas reglas de pérdida parcial: deducible = máx(10 % del nuevo valor, 1.000.000), deducible aplicado = mín(deducible, nuevo valor), indemnización = nuevo valor − deducible aplicado. | 201 con `estado = APROBADA` |
| A-8 | Se permiten varias ampliaciones: cada una parte del valor vigente de la reclamación. | — |
| A-9 | `Idempotency-Key` (UUID) obligatorio, con la misma semántica que en la radicación: mismo valor → misma respuesta; mismo valor con otro cuerpo → 422. | 400 / 422 |
| A-10 | **No se llama a la PTA.** El contrato de la sección 4.2 no tiene operación para modificar una orden. El taller ya conoce el nuevo valor porque es quien lo pidió. Pendiente con negocio: cómo se comunica a Conecta. | — |
| A-11 | Vigencia, plan y pérdida total previa **no** se vuelven a evaluar: se evaluaron al aprobar el aviso. | — |

**Autenticación:** el endpoint usa el mismo token de servicio del canal que los demás (`TokenCanalFilter`, sección 4.2: "todos los endpoints exigen el token"). No tienes que hacer nada: el filtro ya protege cualquier ruta nueva.

### Casos de ejemplo (datos semilla; úsalos en las pruebas)

| Caso | Reclamación | Valor actual | Adicional | Valor comercial | Resultado esperado |
|---|---|---|---|---|---|
| E-1 | R-0001 (JRT482) | 6.400.000 | 2.000.000 | 81.500.000 | APROBADA: nuevo 8.400.000; deducible 1.000.000 (10 % = 840.000 < mínimo); indemnización 7.400.000 |
| E-2 | R-0002 (JRT482) | 12.800.000 | 1.200.000 | 81.500.000 | APROBADA: nuevo 14.000.000; deducible 1.400.000; indemnización 12.600.000 |
| E-3 | R-0007 (TGW118) | 4.200.000 | 40.000.000 | 49.800.000 | REQUIERE_REVISION: 44.200.000 ≥ 37.350.000 (umbral); la reclamación no cambia |
| E-4 | TGW118 | 4.200.000 | 33.150.000 | 49.800.000 | REQUIERE_REVISION: 37.350.000 es **exactamente** el umbral (el umbral es inclusivo) |
| E-5 | R-0003 (pérdida total) | — | 1.000.000 | — | 409 AMPLIACION_NO_APLICA |

> Las reclamaciones semilla con pérdida parcial tienen `estado_orden` NULL (histórico). Para las pruebas de API **radica primero** una reclamación nueva y márcala como `CREADA` con `registrarOrdenCreada(...)` desde el repositorio, o usa directamente el dominio con los valores de la tabla.

---

## 3. Contrato del endpoint

```
POST /reclamaciones/{id}/ampliacion
Authorization: Bearer <token de canal>
Idempotency-Key: <UUID>
Content-Type: application/json

{
  "codigoTaller": "T-BOG-019",
  "ordenId": "OT-2291877",
  "valorAdicional": 2000000,
  "descripcion": "Daño oculto en soporte del radiador"
}
```

Respuesta 201:

```json
{
  "id": "b3c1…",
  "reclamacionId": "8d97…",
  "numeroReclamacion": "RDM000001000",
  "estado": "APROBADA",
  "valorAnterior": 6400000,
  "valorAdicional": 2000000,
  "valorNuevo": 8400000,
  "deducibleAnterior": 1000000,
  "deducibleNuevo": 1000000,
  "indemnizacionAnterior": 5400000,
  "indemnizacionNueva": 7400000
}
```

Con `REQUIERE_REVISION`, `deducibleNuevo` e `indemnizacionNueva` son `null`.

Errores (formato `ProblemDetail`, como el resto del servicio): 400 cuerpo inválido · 401 sin token · 404 reclamación no existe · 409 `AMPLIACION_NO_APLICA` / `TALLER_NO_CORRESPONDE` / modificación concurrente · 422 Idempotency-Key reutilizada con otro cuerpo.

---

## 4. Paso a paso

### Paso 1 — Migración `V3__ampliaciones.sql`

Crea `src/main/resources/db/migration/V3__ampliaciones.sql`:

```sql
CREATE TABLE ampliacion (
    id                      VARCHAR(36)  PRIMARY KEY,
    reclamacion_id          VARCHAR(36)  NOT NULL REFERENCES reclamacion (id),
    idempotency_key         UUID         NOT NULL,
    solicitud_hash          VARCHAR(64)  NOT NULL,
    codigo_taller           VARCHAR(20)  NOT NULL,
    orden_id                VARCHAR(40)  NOT NULL,
    descripcion             VARCHAR(500) NOT NULL,
    estado                  VARCHAR(20)  NOT NULL CHECK (estado IN ('APROBADA', 'REQUIERE_REVISION')),
    valor_anterior          BIGINT       NOT NULL,
    valor_adicional         BIGINT       NOT NULL CHECK (valor_adicional > 0),
    valor_nuevo             BIGINT       NOT NULL,
    deducible_anterior      BIGINT       NOT NULL,
    deducible_nuevo         BIGINT,
    indemnizacion_anterior  BIGINT       NOT NULL,
    indemnizacion_nueva     BIGINT,
    creado_en               TIMESTAMP    NOT NULL,
    CONSTRAINT uq_ampliacion_idempotency UNIQUE (idempotency_key)
);

CREATE INDEX ix_ampliacion_reclamacion ON ampliacion (reclamacion_id);
```

**Comprueba:** `.\mvnw.cmd test`. Todo debe seguir pasando (Flyway aplica V3 al arrancar).

### Paso 2 — Regla en el dominio (con sus pruebas primero)

1. Crea `dominio/EstadoAmpliacion.java`: `public enum EstadoAmpliacion { APROBADA, REQUIERE_REVISION }`.
2. Crea `dominio/ResultadoAmpliacion.java`:

```java
public record ResultadoAmpliacion(EstadoAmpliacion estado, long valorNuevo, Long deducibleNuevo, Long indemnizacionNueva) {
}
```

3. En `Liquidador.java` agrega el método (reutiliza las reglas existentes, no las copies):

```java
/** Reglas A-5 a A-7 de GUIA-EXTENSION.md. Función pura. */
public ResultadoAmpliacion ampliar(long valorActual, long valorAdicional, long valorComercial) {
    long valorNuevo = Math.addExact(valorActual, valorAdicional);
    if (clasificar(Amparo.DANOS, valorNuevo, valorComercial) == TipoPerdida.TOTAL) {
        return new ResultadoAmpliacion(EstadoAmpliacion.REQUIERE_REVISION, valorNuevo, null, null);
    }
    Liquidacion l = liquidarParcial(valorNuevo, false);
    return new ResultadoAmpliacion(EstadoAmpliacion.APROBADA, valorNuevo, l.deducibleAplicado(), l.indemnizacion());
}
```

4. En `LiquidadorTest.java` agrega una clase `@Nested class Ampliacion` con los casos **E-1 a E-4** de la tabla. Escribe primero las pruebas, córrelas (deben fallar), luego el código.

**Comprueba:** `.\mvnw.cmd test -Dtest=LiquidadorTest`.

### Paso 3 — Entidad y repositorio

1. `reclamacion/Ampliacion.java`: entidad JPA con los campos de la tabla. Copia el estilo de `Reclamacion.java`: constructor `protected` vacío, método estático `nueva(...)`, solo getters y un `toString` sin la descripción.
2. `reclamacion/AmpliacionRepository.java`:

```java
public interface AmpliacionRepository extends JpaRepository<Ampliacion, String> {
    Optional<Ampliacion> findByIdempotencyKey(UUID idempotencyKey);
}
```

3. En `Reclamacion.java` agrega un método que cambie los tres valores juntos (no agregues setters sueltos):

```java
public void aplicarAmpliacion(long valorNuevo, long deducibleNuevo, long indemnizacionNueva) {
    this.valorReparacion = valorNuevo;
    this.deducibleAplicado = deducibleNuevo;
    this.indemnizacion = indemnizacionNueva;
}
```

### Paso 4 — DTOs

- `reclamacion/SolicitudAmpliacion.java` (record), con validaciones:
  - `@NotBlank @Size(max = 20) String codigoTaller`
  - `@NotBlank @Size(max = 40) String ordenId`
  - `@NotNull @Positive Long valorAdicional`
  - `@NotBlank @Size(max = 500) String descripcion`
  - `toString()` que **no** muestre la descripción.
- `reclamacion/AmpliacionResponse.java` (record) con los campos de la sección 3 y un `static AmpliacionResponse de(Ampliacion a, Reclamacion r)`.

### Paso 5 — Servicio

Crea `reclamacion/AmpliacionService.java`. Esqueleto:

```java
@Service
public class AmpliacionService {

    // inyecta: ReclamacionRepository, AmpliacionRepository, VehiculoRepository, Liquidador, Cifrador, Clock

    @Transactional
    public Ampliacion ampliar(String reclamacionId, UUID idempotencyKey, SolicitudAmpliacion s) {
        String huella = cifrador.huella(/* campos de s unidos con un separador, como HuellaSolicitud */);
        // 1. Idempotencia (A-9): si existe la clave, devuelve la misma ampliación;
        //    si la huella no coincide → throw new IdempotenciaConflictoException()
        // 2. Reclamación (A-1): reclamaciones.findById(...) o RecursoNoEncontradoException
        // 3. Estado (A-2) y taller (A-3): si no cumple → throw new AmpliacionNoPermitidaException("AMPLIACION_NO_APLICA" | "TALLER_NO_CORRESPONDE")
        // 4. Valor comercial vigente: vehiculos.findById(r.getPlaca())
        // 5. ResultadoAmpliacion res = liquidador.ampliar(r.getValorReparacion(), s.valorAdicional(), v.getValorComercial());
        // 6. Guarda la Ampliacion con los valores ANTERIORES y NUEVOS (lee los anteriores antes de modificar r)
        // 7. Si res.estado() == APROBADA → r.aplicarAmpliacion(...)
        // 8. log.info con id de reclamación, número, estado y valores; NUNCA la descripción
    }
}
```

**Concurrencia:** `Reclamacion` tiene `@Version`. Si dos ampliaciones de la misma reclamación llegan a la vez, una fallará con `ObjectOptimisticLockingFailureException` al confirmar. Tradúcela a 409 (paso 7); el taller reintenta y la segunda parte del valor ya ampliado (A-8). No uses bloqueos de póliza (ver INCIDENTE.md).

### Paso 6 — Controlador

En `ReclamacionController.java` (o en un `AmpliacionController` nuevo con `@RequestMapping("/reclamaciones")`):

```java
@PostMapping("/{id}/ampliacion")
public ResponseEntity<AmpliacionResponse> ampliar(@PathVariable String id,
        @RequestHeader("Idempotency-Key") UUID idempotencyKey,
        @Valid @RequestBody SolicitudAmpliacion solicitud) {
    // llama al servicio; maneja DataIntegrityViolationException como en radicar()
    // (dos reenvíos simultáneos con la misma clave) y responde 201
}
```

### Paso 7 — Errores

1. Crea `api/AmpliacionNoPermitidaException.java` con un campo `codigo`.
2. En `ManejadorErrores.java`:

```java
@ExceptionHandler(AmpliacionNoPermitidaException.class)
ProblemDetail ampliacionNoPermitida(AmpliacionNoPermitidaException e) {
    ProblemDetail p = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    p.setProperty("codigo", e.getCodigo());
    return p;
}

@ExceptionHandler(ObjectOptimisticLockingFailureException.class)
ProblemDetail concurrente(ObjectOptimisticLockingFailureException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "La reclamación cambió; reintente");
}
```

### Paso 8 — Pruebas de API

Crea `src/test/java/.../api/AmpliacionApiTest.java` copiando la cabecera de `ReclamacionesApiTest` (`@SpringBootTest`, `@AutoConfigureMockMvc`, `@ActiveProfiles("test")`, `@Transactional`, reloj fijo). Casos mínimos:

- [ ] 201 APROBADA (E-1) y `GET /reclamaciones/{id}` muestra el nuevo `valorReparacion` e `indemnizacion`.
- [ ] 201 REQUIERE_REVISION (E-3) y la reclamación **no** cambia.
- [ ] Dos ampliaciones seguidas se acumulan (A-8).
- [ ] 409 AMPLIACION_NO_APLICA: reclamación rechazada, pérdida total (R-0003) y orden `PENDIENTE`.
- [ ] 409 TALLER_NO_CORRESPONDE: otro `codigoTaller` u otro `ordenId`.
- [ ] 404 reclamación inexistente; 401 sin token; 400 sin `Idempotency-Key`, `valorAdicional` ≤ 0 o descripción de más de 500 caracteres.
- [ ] Reenvío con la misma clave → misma ampliación, sin duplicar; misma clave y otro cuerpo → 422.

**Comprueba:** `.\mvnw.cmd test`. Todo en verde.

### Paso 9 — Documentación

- `README.md`: agrega la fila del endpoint a la tabla "Endpoints".
- `DECISIONES.md`: una entrada D-xx con lo que hayas decidido (p. ej. por qué A-6 no reclasifica automáticamente).

---

## 5. Lista de verificación antes de abrir el PR

- [ ] No modifiqué ninguna migración `V1`/`V2`; agregué `V3`.
- [ ] La regla está en `Liquidador` y tiene pruebas unitarias sin Spring.
- [ ] Montos en `long`, sumas con `Math.addExact`; nada de `double`.
- [ ] La fecha/hora sale del `Clock` inyectado, nunca de `LocalDateTime.now()` sin reloj.
- [ ] No registro en logs la descripción ni el cuerpo de la solicitud, ni datos personales.
- [ ] No llamo a la PTA ni a otro sistema dentro de la transacción (A-10).
- [ ] Los errores salen como `ProblemDetail` y no repiten los valores recibidos.
- [ ] `.\mvnw.cmd test` pasa completo.

## 6. Errores comunes

| Síntoma | Causa probable | Solución |
|---|---|---|
| `Schema validation: missing table [ampliacion]` | La entidad no coincide con la migración (nombre de tabla o columna). | Revisa `@Table` y `@Column(name = ...)` contra `V3`. |
| `wrong column type ... found [character], expecting [varchar]` | Usaste `CHAR` en la migración. | Usa `VARCHAR`. |
| `FlywayValidateException: checksum mismatch` | Editaste una migración ya aplicada. | Revierte el cambio y crea `V4`. |
| La prueba de API ve valores viejos | Leíste la reclamación antes de que se guardara la ampliación, en otra transacción. | Lee después de la llamada, o usa `GET /reclamaciones/{id}`. |
| 401 en tus pruebas | Falta `Authorization: Bearer token-prueba-app`. | Agrégalo (ver `ReclamacionesApiTest.TOKEN`). |
