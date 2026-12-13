package com.pizzastore.service;

import com.pizzastore.pricing.PricingEngine;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/** Starts the order service. Spring finds the classes in the packages under this one. */
@SpringBootApplication
public class OrderServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderServiceApplication.class, args);
    }

    /** The same pricing rules the CLI uses: one source of truth for totals. */
    @Bean
    PricingEngine pricingEngine() {
        return PricingEngine.standard();
    }
}
