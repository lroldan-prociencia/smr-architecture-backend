package com.smr.template.config;

import com.smr.template.api.filter.AuditContextFilter;
import com.smr.template.api.filter.OperationIdResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManagerResolver;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Seguridad Zero Trust: todo endpoint exige un JWT válido de uno de los dos emisores de confianza (M01 para usuarios
 * y Cognito para aplicaciones, ADR-029 §3.4), elegido por {@code iss} en {@link JwtTokenConfig}. El gateway no
 * valida el token del usuario: esta cadena es la única barrera (niega por defecto). La autorización por recurso se
 * declara con {@code @PreAuthorize}: roles para usuarios y scopes para aplicaciones.
 *
 * <p>Solo quedan públicas las sondas de salud y la documentación OpenAPI; esta última está
 * deshabilitada fuera del perfil {@code dev} ({@code springdoc.*.enabled=false}).
 *
 * <p>El 401 (token ausente o inválido) y el 403 de la propia cadena de seguridad se delegan en
 * {@code GlobalExceptionHandler} para responder el mismo {@code ProblemDetail} que el resto de la API
 * (ADR-016); el 401 conserva la cabecera {@code WWW-Authenticate}
 * ({@link ProblemDetailAuthenticationEntryPoint}).
 *
 * <p>{@link AuditContextFilter} va después de la autorización: fija el contexto de auditoría (ADR-026) con el
 * actor del JWT ya validado, antes de que la petición llegue al controlador.
 *
 * <p>{@code proxyTargetClass = true}: los controladores implementan interfaces generadas por
 * openapi-generator; un proxy JDK de esa interfaz no conserva {@code @RestController} y Spring MVC
 * dejaría de registrar sus rutas.
 */
@Configuration
@EnableMethodSecurity(proxyTargetClass = true)
public class SecurityConfig {

    private static final String[] PUBLIC_PATHS = {
        "/actuator/health/**",
        "/actuator/info",
        "/v3/api-docs/**",
        "/swagger-ui.html",
        "/swagger-ui/**"
    };

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver handlerExceptionResolver,
            BeanFactory beanFactory,
            AuthenticationManagerResolver<HttpServletRequest> jwtIssuerAuthenticationManagerResolver) throws Exception {
        AuthenticationEntryPoint entryPoint = new ProblemDetailAuthenticationEntryPoint(handlerExceptionResolver);
        AccessDeniedHandler accessDeniedHandler = (request, response, accessDeniedException) ->
                handlerExceptionResolver.resolveException(request, response, null, accessDeniedException);
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(PUBLIC_PATHS).permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .oauth2ResourceServer(oauth2 -> oauth2
                        .authenticationManagerResolver(jwtIssuerAuthenticationManagerResolver)
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .addFilterAfter(new AuditContextFilter(new OperationIdResolver(beanFactory)), AuthorizationFilter.class)
                .build();
    }
}
