package com.learnrun.auth

import com.fasterxml.jackson.databind.ObjectMapper
import com.learnrun.shared.error.ErrorBody
import com.learnrun.shared.error.ErrorCodes
import com.learnrun.shared.error.ErrorResponse
import com.learnrun.shared.web.TraceIds
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.access.intercept.AuthorizationFilter

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
@EnableConfigurationProperties(JwtProperties::class)
class SecurityConfig {
    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        jwtService: JwtService,
        sessions: AccountSessionReader,
        objectMapper: ObjectMapper,
    ): SecurityFilterChain {
        val writer = ErrorWriter(objectMapper)
        http
            .csrf { it.disable() }
            .httpBasic { it.disable() }
            .formLogin { it.disable() }
            .logout { it.disable() }
            .requestCache { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .authorizeHttpRequests {
                // openapi에서 security: []인 경로만 연다.
                it
                    .requestMatchers(HttpMethod.POST, "$API/auth/challenges", "$API/auth/google", "$API/auth/refresh")
                    .permitAll()
                    .requestMatchers(HttpMethod.GET, "$API/consent-documents")
                    .permitAll()
                    .requestMatchers("/error")
                    .permitAll()
                    .anyRequest()
                    .authenticated()
            }.exceptionHandling {
                it
                    .authenticationEntryPoint { request, response, _ ->
                        val failure =
                            request.getAttribute(JwtAuthenticationFilter.FAILURE_ATTRIBUTE) as? AuthFailure
                                ?: AuthFailure(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHENTICATED)
                        writer.write(request, response, failure)
                    }.accessDeniedHandler { request, response, _ ->
                        writer.write(request, response, AuthFailure(HttpStatus.FORBIDDEN, ErrorCodes.ACCOUNT_BLOCKED))
                    }
            }.addFilterBefore(JwtAuthenticationFilter(jwtService, sessions), AuthorizationFilter::class.java)
        return http.build()
    }

    private class ErrorWriter(
        private val objectMapper: ObjectMapper,
    ) {
        fun write(
            request: HttpServletRequest,
            response: HttpServletResponse,
            failure: AuthFailure,
        ) {
            val message =
                when (failure.code) {
                    ErrorCodes.ACCOUNT_BLOCKED -> "이 계정은 사용할 수 없어요."
                    else -> "로그인이 필요해요."
                }
            response.status = failure.status.value()
            response.contentType = MediaType.APPLICATION_JSON_VALUE
            response.characterEncoding = Charsets.UTF_8.name()
            val body = ErrorResponse(ErrorBody(failure.code, message, TraceIds.current(request), emptyMap()))
            objectMapper.writeValue(response.outputStream, body)
        }
    }

    companion object {
        const val API = "/api/v1"
    }
}
