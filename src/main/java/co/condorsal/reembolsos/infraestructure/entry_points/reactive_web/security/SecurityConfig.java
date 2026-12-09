package co.condorsal.reembolsos.infraestructure.entry_points.reactive_web.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.authentication.AuthenticationWebFilter;
import org.springframework.security.web.server.authentication.ServerAuthenticationEntryPointFailureHandler;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;

/** Token de servicio por Bearer; cada endpoint se declara aquí y lo demás se niega. */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    @Bean
    public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http,
                                                         TokenServicioAuthenticationManager authenticationManager,
                                                         TokenServicioAuthenticationConverter authenticationConverter,
                                                         SecurityErrorHandler errorHandler) {
        AuthenticationWebFilter filtroToken = new AuthenticationWebFilter(authenticationManager);
        filtroToken.setServerAuthenticationConverter(authenticationConverter);
        filtroToken.setAuthenticationFailureHandler(new ServerAuthenticationEntryPointFailureHandler(errorHandler));
        filtroToken.setSecurityContextRepository(NoOpServerSecurityContextRepository.getInstance());

        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .addFilterAt(filtroToken, SecurityWebFiltersOrder.AUTHENTICATION)
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers(HttpMethod.POST, "/reembolsos").authenticated()
                        .pathMatchers(HttpMethod.GET, "/reembolsos/*", "/asegurados/*/acumulados").authenticated()
                        .anyExchange().denyAll())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(errorHandler)
                        .accessDeniedHandler(errorHandler))
                .build();
    }
}
