---
name: escribir-pruebas
description: Genera pruebas unitarias (JUnit 6 + AssertJ + Mockito), de contrato o de arquitectura ArchUnit respetando el estándar de una sola regla por caso de prueba y nombres descriptivos en inglés.
---

# Generación de Pruebas Estandarizadas (Java 25 + JUnit 6 + AssertJ)

Crea o amplía las pruebas para `$ARGUMENTS` siguiendo estas reglas estrictas:

## 1. Selección de Herramientas por Módulo

- **`*-domain`:** **JUnit 6 + AssertJ** (`assertThat`, `assertThatThrownBy`). Sin Mockito (el pom no lo incluye): el dominio se prueba con objetos reales.
- **`*-application`:** **JUnit 6 + AssertJ + Mockito** (`@ExtendWith(MockitoExtension.class)`). Prohibido levantar contexto Spring (`@SpringBootTest`); instancia el servicio con `new` pasando los puertos mockeados. Mockea únicamente interfaces de puertos (`ContestRepository`), nunca `record`.
- **`*-api`:** `@WebMvcTest(<Controller>.class)` + `MockMvc` + AssertJ para validar Bean Validation, seguridad (`@PreAuthorize`) y traducción de excepciones de dominio a `ProblemDetail` (RFC 9457).
  - El módulo `*-api` no tiene clase `@SpringBootApplication`: crea en `src/test/java/com/smr/<servicio>/api/` una clase mínima `@SpringBootConfiguration @EnableAutoConfiguration` para que `@WebMvcTest` encuentre configuración.
  - Para probar `@PreAuthorize` y JWT se necesita la dependencia de test de Spring Security (`spring-security-test`, con `jwt()` / `@WithMockUser`). Si no está en el `pom.xml` del módulo, propón agregarla (requiere confirmación del usuario) antes de escribir esas pruebas.
  - Mockea el caso de uso de `*-application` con `@MockitoBean`.
- **`*-contract-tests`:** Pruebas sobre la aplicación ensamblada (`@SpringBootTest` + `MockMvc`) verificando que las respuestas cumplan `openapi/*-v1.yaml`.
- **`*-bootstrap`:** **ArchUnit** (`HexagonalArchitectureTest.java`), una regla por `@ArchTest` (ver `.claude/rules/bootstrap-archunit.md`).

## 2. Reglas de Diseño Obligatorias

1. **Una sola regla por `@Test`:** Cada método de prueba verifica un único comportamiento o regla de negocio. Usa `@ParameterizedTest` con `@ValueSource` / `@CsvSource` cuando evalúes múltiples valores límite de una misma regla.
2. **Nomenclatura en inglés:** Usa nombres que describan acción y resultado esperado:
   - _Ejemplo:_ `shouldThrowInvalidRequestedAmountExceptionWhenRequestedAmountIsNegative()`
   - _Ejemplo:_ `shouldReturn409ProblemDetailWhenOptimisticLockVersionConflicts()`
3. **Estructura AAA clara:** Organiza cada test con bloques limpios `// Given`, `// When`, `// Then` (o `assertThatThrownBy` para excepciones).
4. **Cero datos sensibles reales:** Usa identificadores ficticios (`UUID.randomUUID()`) y nunca datos personales reales ni credenciales.

## 3. Ejecución y Verificación

- Desde la carpeta del microservicio, ejecuta la prueba de forma aislada y confirma que pasa en verde:
  `mvn -q -o -pl <modulo> -am test -Dtest=<NombreClaseTest> -Dsurefire.failIfNoSpecifiedTests=false`
