package com.fluveny.fluveny_backend.content.web;

import com.fluveny.fluveny_backend.platform.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * A virada (história 8.10): a publicação do pacote do repositório ({@code
 * AdminUnitVersionController#publish}) só vale nos perfis {@code local} ou {@code test}, e nunca
 * com {@code prod} ativo. Fora deles responde {@code 404 BUNDLE_PUBLISH_DISABLED} depois da
 * autenticação e do papel (os filtros de segurança rodam antes) e antes de ler o corpo e os
 * parâmetros: corpo malformado ou {@code ?publish=abc} também dão {@code 404}.
 */
@Configuration(proxyBeanMethods = false)
class BundlePublishGate implements WebMvcConfigurer, HandlerInterceptor {

    static final Profiles ENABLED = Profiles.of("(local | test) & !prod");

    private final boolean enabled;

    BundlePublishGate(Environment environment) {
        this.enabled = environment.acceptsProfiles(ENABLED);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this);
    }

    @Override
    public boolean preHandle(
            HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!this.enabled
                && handler instanceof HandlerMethod method
                && method.getBeanType() == AdminUnitVersionController.class
                && method.getMethod().getName().equals("publish")) {
            throw new ApiException(
                    HttpStatus.NOT_FOUND,
                    "BUNDLE_PUBLISH_DISABLED",
                    "A publicação do pacote do repositório foi desligada; publique pelo rascunho.");
        }
        return true;
    }
}
