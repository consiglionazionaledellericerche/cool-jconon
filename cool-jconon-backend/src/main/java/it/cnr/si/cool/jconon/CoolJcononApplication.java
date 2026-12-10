/*
 *    Copyright (C) 2019  Consiglio Nazionale delle Ricerche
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

package it.cnr.si.cool.jconon;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.freemarker.FreeMarkerAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ImportResource;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import org.tuckey.web.filters.urlrewrite.UrlRewriteFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;


@SpringBootApplication(exclude = FreeMarkerAutoConfiguration.class)
@ImportResource({"classpath*:META-INF/cool-common-web-context.xml", "classpath*:META-INF/cool-model-context.xml", "classpath*:META-INF/jconon-*-context.xml"})
@EnableScheduling
@EnableConfigurationProperties
public class CoolJcononApplication {
	private static final Logger LOGGER = LoggerFactory.getLogger(CoolJcononApplication.class);


	@Bean
	public UrlRewriteFilter getUrlRewriteFilter() {
		UrlRewriteFilter urlRewriteFilter = new UrlRewriteFilter();
		return urlRewriteFilter;
	}

	public static void main(String[] args) {
		SpringApplication.run(CoolJcononApplication.class, args);
	}

	/**
	 * Origini ammesse per le chiamate da un altro indirizzo (separate da virgola): per default i frontend di
	 * frontend.urls. Solo se non è configurato nessuno dei due resta "*", come prima.
	 */
	@Value("${cors.allowed-origins:${frontend.urls:}}")
	private String corsAllowedOrigins;

	@Bean
	public CorsFilter corsFilter() {
		final UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		final CorsConfiguration config = new CorsConfiguration();
		final List<String> origins = Arrays.stream(Optional.ofNullable(corsAllowedOrigins).orElse("").split(","))
				.map(String::trim)
				.map(origin -> origin.replaceAll("/+$", ""))
				.filter(origin -> !origin.isEmpty())
				.collect(Collectors.toList());
		if (origins.isEmpty()) {
			LOGGER.warn("CORS: nessuna origine configurata (cors.allowed-origins o frontend.urls), ammesse tutte");
			config.addAllowedOrigin("*");
		} else {
			// l'origine è schema://host[:porta]: da un frontend.urls con un percorso si tiene solo quella parte
			origins.stream()
					.map(origin -> origin.replaceAll("^(https?://[^/]+).*$", "$1"))
					.distinct()
					.forEach(config::addAllowedOrigin);
		}
		config.addAllowedHeader("*");
		config.addAllowedMethod("OPTIONS");
		config.addAllowedMethod("HEAD");
		config.addAllowedMethod("GET");
		config.addAllowedMethod("PUT");
		config.addAllowedMethod("POST");
		config.addAllowedMethod("DELETE");
		config.addAllowedMethod("PATCH");
		// nome del file scaricato (es. estrazioni Excel): leggibile dal frontend anche su un altro indirizzo
		config.addExposedHeader("Content-Disposition");
		source.registerCorsConfiguration("/**", config);
		return new CorsFilter(source);
	}
}
