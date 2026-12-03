package app;

/**
 * What a client sends to place an order. The checks below run while the JSON is read,
 * so a bad request gets a 400 that says what's wrong, before any of our code runs.
 */
public record NewOrder(String sku, int qty) {

    public NewOrder {
        if (sku == null || sku.isBlank()) throw new IllegalArgumentException("sku is required");
        if (qty < 1) throw new IllegalArgumentException("qty must be at least 1");
    }
}
