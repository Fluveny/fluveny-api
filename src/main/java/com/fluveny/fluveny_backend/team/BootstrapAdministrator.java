package com.fluveny.fluveny_backend.team;

import com.fluveny.fluveny_backend.account.AccountSetup;
import com.fluveny.fluveny_backend.account.AccountStatus;
import com.fluveny.fluveny_backend.account.StaffAccount;
import com.fluveny.fluveny_backend.platform.security.Role;
import java.util.List;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * O primeiro Administrador (história 4.1, FR-32, AD-13): na partida, com {@code
 * fluveny.bootstrap.admin-email} ({@code BOOTSTRAP_ADMIN_EMAIL}) preenchida e nenhum usuário {@code
 * ADMIN} em qualquer status, cria a conta {@code ADMIN} {@code INVITED} pelo {@link AccountSetup}
 * de {@code account}, que grava o token e enfileira o e-mail com o link de definição de senha.
 *
 * <p>Idempotente: com qualquer {@code ADMIN}, não cria nada. Se o único {@code ADMIN} ainda está
 * {@code INVITED} sem link no prazo (7 dias), emite um link novo para ele; com link no prazo, não
 * manda nada. E-mail já de outra conta: erro no log, sem o e-mail, e nada é criado.
 *
 * <p>Sem a variável (ou vazia), o bean nem existe: os {@code @SpringBootTest} sem Mongo sobem sem
 * ele. Uma falha (Mongo fora do ar) vai para o log sem a mensagem, que pode trazer o e-mail, e a
 * API sobe do mesmo jeito; a próxima partida tenta de novo.
 */
@Component
@Conditional(BootstrapAdministrator.EmailConfigured.class)
class BootstrapAdministrator implements ApplicationRunner {

    static final String PROPERTY = "fluveny.bootstrap.admin-email";

    /** Uma forma mínima de e-mail: algo, arroba, domínio com ponto, sem espaço. */
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdministrator.class);

    private final AccountSetup setup;

    private final String email;

    BootstrapAdministrator(AccountSetup setup, @Value("${" + PROPERTY + ":}") String email) {
        this.setup = setup;
        this.email = email.strip();
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            bootstrap();
        } catch (RuntimeException ex) {
            // Sem a mensagem: a do driver pode trazer o e-mail.
            log.error(
                    "Primeiro Administrador: falha na partida ({}). Nada foi criado.",
                    ex.getClass().getName());
        }
    }

    /** O que o runner faz; o teste chama direto. */
    void bootstrap() {
        if (!EMAIL.matcher(this.email).matches()) {
            log.error(
                    "Primeiro Administrador não criado: BOOTSTRAP_ADMIN_EMAIL não parece um"
                            + " e-mail.");
            return;
        }
        List<StaffAccount> admins = this.setup.accountsWithRole(Role.ADMIN);
        if (admins.isEmpty()) {
            switch (this.setup.invite(this.email, Role.ADMIN, null)) {
                case INVITED ->
                        log.info(
                                "Primeiro Administrador criado como convidado; o link de"
                                        + " definição de senha foi para a fila de e-mail.");
                case EMAIL_TAKEN ->
                        log.error(
                                "Primeiro Administrador não criado: o e-mail de"
                                        + " BOOTSTRAP_ADMIN_EMAIL já pertence a outra conta.");
            }
            return;
        }
        if (admins.size() == 1 && admins.getFirst().status() == AccountStatus.INVITED) {
            String id = admins.getFirst().id();
            if (!this.setup.hasEmail(id, this.email)) {
                // Sem os endereços. O link segue indo para o convidado que já existe.
                log.error(
                        "Primeiro Administrador: o convite pendente é de outro e-mail que o de"
                                + " BOOTSTRAP_ADMIN_EMAIL; o link vai para o e-mail do convite.");
            }
            if (this.setup.renewExpiredLink(id)) {
                log.info(
                        "Primeiro Administrador ainda convidado e sem link no prazo: um link novo"
                                + " foi para a fila de e-mail.");
            } else {
                log.info(
                        "Primeiro Administrador ainda convidado, com link no prazo: nada a"
                                + " enviar.");
            }
            return;
        }
        log.info("Primeiro Administrador: já existe Administrador; nada a criar.");
    }

    /** Liga o bean só com o e-mail preenchido (a propriedade existe sempre, vazia por padrão). */
    static class EmailConfigured implements Condition {

        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return StringUtils.hasText(context.getEnvironment().getProperty(PROPERTY));
        }
    }
}
