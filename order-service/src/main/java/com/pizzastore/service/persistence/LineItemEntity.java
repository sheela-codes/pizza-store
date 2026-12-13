package com.pizzastore.service.persistence;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.ArrayList;
import java.util.List;

/** One row of {@code order_line_items}: a pizza size, quantity and toppings, with its prices. */
@Entity
@Table(name = "order_line_items")
public class LineItemEntity {

    /** Sequential, so it also gives the order in which items were added. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private OrderEntity order;

    @Column(nullable = false, length = 20)
    private String size;

    private int quantity;

    @ElementCollection
    @CollectionTable(name = "line_item_toppings", joinColumns = @JoinColumn(name = "line_item_id"))
    @Column(name = "topping", nullable = false, length = 40)
    private List<String> toppings = new ArrayList<>();

    // Prices in cents, computed by pricing-core and stored as a snapshot.
    private long unitPriceCents;
    private long lineTotalCents;

    /** For JPA only. */
    protected LineItemEntity() {
    }

    public LineItemEntity(String size, int quantity, List<String> toppings, long unitPriceCents, long lineTotalCents) {
        this.size = size;
        this.quantity = quantity;
        this.toppings.addAll(toppings);
        this.unitPriceCents = unitPriceCents;
        this.lineTotalCents = lineTotalCents;
    }

    /** Called by OrderEntity when the item is added to an order. */
    void setOrder(OrderEntity order) {
        this.order = order;
    }

    public Long getId() { return id; }
    public String getSize() { return size; }
    public int getQuantity() { return quantity; }
    public List<String> getToppings() { return List.copyOf(toppings); }
    public long getUnitPriceCents() { return unitPriceCents; }
    public long getLineTotalCents() { return lineTotalCents; }
}
