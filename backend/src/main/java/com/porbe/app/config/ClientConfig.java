package com.porbe.app.config;

import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Reloj de la aplicación y clientes HTTP hacia Yahoo Finance, Stock Analysis y el servicio de WhatsApp. */
@Configuration
@EnableConfigurationProperties({ClientConfig.MarketDataProperties.class, WhatsAppProperties.class})
public class ClientConfig {

    @Bean
    RestClient yahooFinanceRestClient(MarketDataProperties properties) {
        return client(properties.baseUrl(), properties.connectTimeoutSeconds(), properties.readTimeoutSeconds())
                .defaultHeader("User-Agent", properties.userAgent())
                .build();
    }

    @Bean
    RestClient stockAnalysisRestClient(@Qualifier("yahooFinanceRestClient") RestClient yahooClient) {
        return yahooClient.mutate().baseUrl("https://stockanalysis.com").build();
    }

    /** Cliente privado que comunica Spring Boot con el servicio Node de WhatsApp Web. */
    @Bean
    RestClient whatsAppRestClient(WhatsAppProperties properties) {
        return client(properties.baseUrl(), properties.connectTimeoutSeconds(), properties.readTimeoutSeconds())
                .defaultHeader("X-Porbe-Internal-Token", properties.internalToken())
                .build();
    }

    @Bean
    Clock applicationClock() {
        return Clock.systemUTC();
    }

    private static RestClient.Builder client(String baseUrl, int connectTimeoutSeconds, int readTimeoutSeconds) {
        var requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(connectTimeoutSeconds));
        requestFactory.setReadTimeout(Duration.ofSeconds(readTimeoutSeconds));
        return RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory);
    }

    /** Parámetros configurables para consultar el proveedor de datos de mercado. */
    @ConfigurationProperties(prefix = "app.market-data.yahoo")
    record MarketDataProperties(String baseUrl, String userAgent, int connectTimeoutSeconds, int readTimeoutSeconds) {
    }
}
