
package com.solucao.hipatec.config;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import jakarta.servlet.*;
import jakarta.servlet.http.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.*;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.cors.*;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.CsrfTokenRepository;

@Configuration
@EnableMethodSecurity
@Import(Acesso.class)
public class SecurityConfig {

        @Bean("sessaoClock")
        java.time.Clock sessaoClock() { return java.time.Clock.systemUTC(); }

        @Bean
        SecurityContextRepository securityContextRepository() {
                return new HttpSessionSecurityContextRepository();
        }

        @Bean
        CsrfTokenRepository csrfTokenRepository(
                        @Value("${server.servlet.session.cookie.secure:true}") boolean secure,
                        @Value("${server.servlet.session.cookie.same-site:None}") String sameSite) {
                var repository = CookieCsrfTokenRepository.withHttpOnlyFalse();

                repository.setCookieCustomizer(cookie -> cookie
                                .sameSite(secure ? "None" : sameSite)
                                .secure(secure)
                                .path("/"));

                return repository;
        }

        @Bean
        SecurityFilterChain filterChain(
                        HttpSecurity http,
                        Acesso acesso,
                        SecurityContextRepository repository,
                        CsrfTokenRepository csrfTokenRepository,
                        @Value("${hipatec.frontend-origin:http://localhost:8100}") String origin) throws Exception {

                var cors = new CorsConfiguration();

                cors.setAllowedOrigins(Arrays.stream(origin.split(","))
                        .map(String::trim)
                        .filter(value -> !value.isBlank())
                        .toList());
                cors.setAllowedMethods(List.of(
                                "GET", "HEAD", "POST", "PUT", "DELETE", "OPTIONS"));
                cors.setAllowedHeaders(List.of(
                                "Content-Type", "Range",
                                "X-CSRF-TOKEN",
                                "X-XSRF-TOKEN"));
                cors.setAllowCredentials(true);

                var source = new UrlBasedCorsConfigurationSource();
                source.registerCorsConfiguration("/**", cors);

                // A mesma allowlist orienta autorização e precedência 401 antes de CSRF.
                var paths = PathPatternRequestMatcher.withDefaults();
                RequestMatcher publicos = new OrRequestMatcher(
                        paths.matcher(HttpMethod.GET, "/"),
                        paths.matcher(HttpMethod.GET, "/auth/csrf"),
                        paths.matcher(HttpMethod.POST, "/auth/login"),
                        // Término idempotente, inclusive após revogação; CsrfFilter permanece obrigatório.
                        paths.matcher(HttpMethod.POST, "/auth/logout"),
                        paths.matcher(HttpMethod.POST, "/auth/recuperacao-senha"),
                        paths.matcher(HttpMethod.POST, "/auth/validar-redefinicao"),
                        paths.matcher(HttpMethod.POST, "/auth/redefinir-senha"),
                        paths.matcher(HttpMethod.POST, "/estudantes"),
                        paths.matcher(HttpMethod.POST, "/mentoras"));

                RequestMatcher permitidasRestrita = new OrRequestMatcher(
                        paths.matcher(HttpMethod.GET, "/auth/restrita"),
                        paths.matcher(HttpMethod.GET, "/auth/csrf"),
                        paths.matcher(HttpMethod.POST, "/auth/restrita/excluir"),
                        paths.matcher(HttpMethod.POST, "/auth/logout"));

                http
                                .cors(c -> c.configurationSource(source))

                                .securityContext(c -> c.securityContextRepository(repository))

                                .csrf(csrf -> csrf
                                                .csrfTokenRepository(csrfTokenRepository)
                                                .csrfTokenRequestHandler(
                                                                new CsrfTokenRequestAttributeHandler()))

                                .authorizeHttpRequests(auth -> auth

                                                .dispatcherTypeMatchers(
                                                                jakarta.servlet.DispatcherType.ERROR)
                                                .permitAll()

                                                .requestMatchers(request -> {
                                                        var a = SecurityContextHolder.getContext().getAuthentication();
                                                        return a != null && a.getPrincipal() instanceof UsuarioSessao u && u.restrita();
                                                }).access((authentication, context) -> new AuthorizationDecision(permitidasRestrita.matches(context.getRequest())))

                                                .requestMatchers(publicos).permitAll()
                                                .requestMatchers("/auth/restrita", "/auth/restrita/excluir").hasAuthority(UsuarioSessao.RESTRITA)

                                                // Rotas que exigem autenticação
                                                .requestMatchers(HttpMethod.GET, "/perfil").authenticated()
                                                .requestMatchers(
                                                                "/auth/session",
                                                                "/perfil/estudantes/*",
                                                                "/perfil/mentoras/*",
                                                                "/perfil/sugestoes",
                                                                "/perfil/*/seguindo",
                                                                "/perfil/*/seguir")
                                                .authenticated()

                                                .requestMatchers(HttpMethod.POST, "/auth/conta/excluir")
                                                .authenticated()

                                                // Administração: conta própria (ROLE_ADMIN), nunca mentora/estudante.
                                                .requestMatchers("/admin/**").hasRole("ADMIN")

                                                .requestMatchers(
                                                                HttpMethod.GET,
                                                                "/mentorias", "/cursos")
                                                .authenticated()

                                                // Apenas mentoras podem criar mentorias
                                                .requestMatchers(
                                                                HttpMethod.POST,
                                                                "/mentorias", "/cursos")
                                                .hasRole("MENTORA")

                                                .requestMatchers("/material-upload", "/mentorias/**", "/cursos/**").authenticated()

                                                .requestMatchers(HttpMethod.GET, "/api/onboarding/status", "/api/onboarding/respostas").hasRole("ESTUDANTE")
                                                .requestMatchers(HttpMethod.POST, "/api/onboarding/respostas").hasRole("ESTUDANTE")

                                                .requestMatchers(HttpMethod.GET, "/vagas", "/vagas/*").authenticated()
                                                .requestMatchers(HttpMethod.POST, "/vagas").hasAnyRole("MENTORA", "ADMIN")
                                                .requestMatchers(HttpMethod.PUT, "/vagas/*").hasAnyRole("MENTORA", "ADMIN")

                                                // Eventos são restritos a sessões válidas, inclusive os públicos.
                                                .requestMatchers("/eventos", "/eventos/**").authenticated()

                                                // Demais operações de publicações exigem login
                                                .requestMatchers("/posts/**").authenticated()

                                                // Bloqueia qualquer rota não declarada
                                                .anyRequest().access((authentication, context) -> {
                                                        // Continua negado, inclusive para novas rotas não declaradas.
                                                        context.getRequest().setAttribute("hipatec.rotaNaoDeclarada", true);
                                                        return new AuthorizationDecision(false);
                                                }))

                                .exceptionHandling(e -> e
                                                .authenticationEntryPoint((req, res, ex) -> res
                                                                .setStatus(HttpServletResponse.SC_UNAUTHORIZED))
                                                .accessDeniedHandler((req, res, ex) -> res
                                                                .setStatus(Boolean.TRUE.equals(req.getAttribute("hipatec.rotaNaoDeclarada"))
                                                                        ? HttpServletResponse.SC_NOT_FOUND
                                                                        : HttpServletResponse.SC_FORBIDDEN)))

                                .logout(l -> l
                                                .logoutUrl("/auth/logout")
                                                .deleteCookies("JSESSIONID")
                                                .logoutSuccessHandler((req, res, auth) -> res
                                                                .setStatus(HttpServletResponse.SC_NO_CONTENT)))

                                // Validação da sessão do usuário
                                .addFilterAfter(new OncePerRequestFilter() {

                                        @Override
                                        protected void doFilterInternal(
                                                        HttpServletRequest request,
                                                        HttpServletResponse response,
                                                        FilterChain chain) throws ServletException, IOException {

                                                var auth = SecurityContextHolder
                                                                .getContext()
                                                                .getAuthentication();

                                                if (auth != null
                                                                && auth.getPrincipal() instanceof UsuarioSessao usuario
                                                                && !acesso.valida(usuario)) {

                                                        new SecurityContextLogoutHandler()
                                                                        .logout(request, response, auth);

                                                        // Prossegue anônimo: CORS/CSRF e endpoints públicos continuam
                                                        // disponíveis; a autorização rejeita os recursos protegidos.

                                                }

                                                // Sessão inexistente/revogada em recurso privado é 401 mesmo sem CSRF.
                                                // Em fluxos públicos e sessões válidas o filtro CSRF continua intacto.
                                                var atual = SecurityContextHolder.getContext().getAuthentication();
                                                if (!new AuthenticationTrustResolverImpl().isAuthenticated(atual)
                                                                && !publicos.matches(request)) {
                                                        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                                                        return;
                                                }
                                                // Dedicated upload accepts CSRF only in headers: never parse multipart in CsrfFilter.
                                                if(request.getRequestURI().equals(request.getContextPath()+"/material-upload") && request.getMethod().equals("POST")
                                                    && request.getHeader("X-XSRF-TOKEN")==null && request.getHeader("X-CSRF-TOKEN")==null) {
                                                    response.setStatus(403);return;
                                                }
                                                chain.doFilter(request, response);
                                        }

                                }, org.springframework.web.filter.CorsFilter.class);

                return http.build();
        }
}
