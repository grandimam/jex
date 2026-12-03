package app;

/** An order as stored, and as the API returns it. */
public record Order(long id, String sku, int qty, Status status) {

    public enum Status { OPEN, CANCELLED }
}
