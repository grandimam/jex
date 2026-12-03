package app;

import jex.db.Db;
import jex.http.HttpError;

import java.util.List;

/** What you can do with orders. Each method is one SQL statement or two. */
public final class Orders {

    private final Db db;

    public Orders(Db db) {
        this.db = db;
    }

    public List<Order> list() {
        return db.all(Order.class, "select * from orders order by id");
    }

    public Order find(long id) {
        return db.one(Order.class, "select * from orders where id = ?", id)
                .orElseThrow(() -> HttpError.notFound("No order " + id));
    }

    public Order place(NewOrder order) {
        var id = db.insert("insert into orders (sku, qty, status) values (?, ?, ?)", order.sku(), order.qty(), Order.Status.OPEN);
        return find(id);
    }

    public Order cancel(long id) {
        var order = find(id);
        if (order.status() != Order.Status.OPEN) {
            throw HttpError.conflict("Order " + id + " is already " + order.status().name().toLowerCase());
        }
        db.exec("update orders set status = ? where id = ?", Order.Status.CANCELLED, id);
        return find(id);
    }
}
