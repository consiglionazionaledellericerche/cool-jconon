package it.cnr.si.cool.jconon.configuration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.Arrays;

@Configuration
@Profile("test-env")   // il nome del tuo profilo di test/dev
public class NoOpMailConfig {

    private static final Logger log = LoggerFactory.getLogger(NoOpMailConfig.class);

    @Bean
    @Primary
    public JavaMailSender noOpMailSender() {
        return new JavaMailSenderImpl() {
            @Override
            public void send(SimpleMailMessage... messages) {
                for (SimpleMailMessage m : messages) {
                    log.warn("Email NON inviata (ambiente di test) a {} - oggetto: '{}'",
                        Arrays.toString(m.getTo()), m.getSubject());
                }
            }

            @Override
            public void send(javax.mail.internet.MimeMessage... messages) {
                log.warn("Email NON inviata (ambiente di test): {} messaggio/i", messages.length);
            }
        };
    }
}
