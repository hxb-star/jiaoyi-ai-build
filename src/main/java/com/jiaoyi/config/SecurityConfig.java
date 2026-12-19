package com.jiaoyi.config;

import java.nio.charset.StandardCharsets;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

import com.jiaoyi.auth.UserAccount;
import com.jiaoyi.auth.UserRepository;

import jakarta.servlet.http.HttpServletResponse;

/**
 * 角色信息的传递过程
 *
 * BasicAuthenticationFilter 解析请求头，把用户名和密码交给 Spring Boot 自动配置的 AuthenticationManager（DaoAuthenticationProvider）；
 * DaoAuthenticationProvider类的retrieveUser()方法 调用上面的 UserDetailsService 加载用户，并用 BCryptPasswordEncoder 校验密码；
 * 验证通过后，它会生成 UsernamePasswordAuthenticationToken，其中的 authorities 就是 [ROLE_PURCHASER]，并把这个 token 放进 SecurityContextHolder（线程级上下文，请求结束后清空）；
 * @EnableMethodSecurity（SecurityConfig.java:27）为 Controller 创建代理，在调用 create(...) 前读取 SecurityContextHolder 中的 Authentication，检查 authorities 是否包含 ROLE_PURCHASER；
 * 认证失败返回 401（authenticationEntryPoint），角色不满足返回 403（accessDeniedHandler）
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public UserDetailsService userDetailsService(UserRepository users) {
        return username -> {
            UserAccount account = users.findByUsername(username)
                    .orElseThrow(() -> new UsernameNotFoundException("用户不存在"));
            return User.withUsername(account.username())
                    .password(account.passwordHash())
                    .roles(account.role().name())
                    .disabled(!account.enabled())
                    .build();
        };
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // 演示阶段使用无状态 HTTP Basic：凭据由调用方在每一个请求显式携带。
                // 生产应替换为组织 SSO / CA / 短时令牌，并强制 HTTPS。
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/", "/index.html", "/app.js", "/styles.css", "/favicon.ico",
                                "/api/seal/public-key", "/api/public/announcements",
                                "/api/public/announcements/**", "/api/finance/callbacks/**",
                                "/error").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().denyAll())
                .httpBasic(basic -> basic.authenticationEntryPoint((request, response, ex) -> {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                    response.getWriter().write("{\"code\":\"UNAUTHORIZED\",\"message\":\"请先登录或凭据不正确\"}");
                }))
                .exceptionHandling(ex -> ex
                        .accessDeniedHandler((request, response, deny) -> {
                            response.setStatus(HttpStatus.FORBIDDEN.value());
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                            response.getWriter().write("{\"code\":\"FORBIDDEN\",\"message\":\"当前账号无权执行该操作\"}");
                        }))
                .headers(h -> h.frameOptions(f -> f.deny()));
        return http.build();
    }
}
