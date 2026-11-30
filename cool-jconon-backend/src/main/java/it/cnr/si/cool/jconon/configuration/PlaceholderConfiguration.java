/*
 * Copyright (C) 2019  Consiglio Nazionale delle Ricerche
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU Affero General Public License as
 *     published by the Free Software Foundation, either version 3 of the
 *     License, or (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU Affero General Public License for more details.
 *
 *     You should have received a copy of the GNU Affero General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package it.cnr.si.cool.jconon.configuration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;
import org.springframework.core.Ordered;

/**
 * Risoluzione dei placeholder (${...}) prima con l'Environment di Spring Boot (application.yaml, profili, variabili
 * d'ambiente, -D, argomenti).
 * <p>
 * Le librerie cool importano un PropertyPlaceholderConfigurer che legge solo classpath*:META-INF/spring/*.properties
 * con ignoreUnresolvablePlaceholders. Veniva applicato per primo: un ${chiave} assente da quei file restava
 * irrisolto e passava al configuratore di Boot, ma un ${chiave:default} prendeva subito il default, ignorando
 * application.yaml e le variabili d'ambiente (es. page.external.role.manager, ace.contesto, frontend.urls,
 * push.vapid.*). Con ordine massimo questo configuratore viene applicato per primo; ignoreUnresolvablePlaceholders
 * lascia al configuratore delle librerie le chiavi che esistono solo nei loro file .properties.
 */
@Configuration
public class PlaceholderConfiguration {

    @Bean
    public static PropertySourcesPlaceholderConfigurer propertySourcesPlaceholderConfigurer() {
        final PropertySourcesPlaceholderConfigurer configurer = new PropertySourcesPlaceholderConfigurer();
        configurer.setOrder(Ordered.HIGHEST_PRECEDENCE);
        configurer.setIgnoreUnresolvablePlaceholders(true);
        return configurer;
    }
}
