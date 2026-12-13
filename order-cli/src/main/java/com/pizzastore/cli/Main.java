package com.pizzastore.cli;

import com.pizzastore.pricing.PricingEngine;

import java.net.URI;
import java.util.Scanner;

/** The customer's order builder. Usage: order-cli [service URL], default http://localhost:8080 */
public class Main {

    public static void main(String[] args) {
        URI service = URI.create(args.length > 0 ? args[0] : "http://localhost:8080");
        PricingEngine pricing = PricingEngine.standard();

        OrderBuilder draft = new OrderBuilder(pricing);
        OrderPrinter printer = new OrderPrinter(System.out);
        draft.onChange(printer::printDraft);               // reprint the running total after every change

        Prompt prompt = new Prompt(new Scanner(System.in), System.out);
        new MenuController(pricing, draft, OrderServiceClient.standard(service), printer, prompt).run();
    }
}
