package gator.websockets.realtime;

import java.sql.DriverManager;

/** Local opt-in check. Shadows every application table with a temporary fixture. */
public final class TokenRetirementSelfCheck {
    public static void main(String[] args) throws Exception {
        try (var db = DriverManager.getConnection("jdbc:postgresql://127.0.0.1:5432/db_gatormail?user=w3apps");
             var sql = db.createStatement()) {
            db.setAutoCommit(false);
            sql.execute("""
                    set local search_path = pg_temp;
                    create temporary table ws_message (message_id int, created_at timestamptz);
                    create temporary table ws_push_delivery (push_delivery_id bigint, attempts int, provider text,
                        status text, last_error text, target_token text, message_id int);
                    create temporary table app_mobile_devices (platform text, push_token text, push_updated_at timestamptz);
                    insert into ws_message values (1,now());
                    insert into ws_push_delivery values (42,2,'fcm','pending',null,'invalid',1);
                    insert into app_mobile_devices values ('android','invalid',now()-interval '1 day'),
                        ('android','renewed',now()), ('android','invalid',now()+interval '1 second'),
                        ('ios','invalid',now()-interval '1 day');
                    """);
            GatorRealtimeCoordinator.retireAndroidToken(db, 42, 1, "stale");
            try (var r = sql.executeQuery("select count(*) from app_mobile_devices where push_token is null")) {
                if (!r.next() || r.getInt(1) != 0) throw new AssertionError("Stale result invalidated a token");
            }
            GatorRealtimeCoordinator.retireAndroidToken(db, 42, 2, "unregistered");
            try (var r = sql.executeQuery("""
                    select count(*) filter(where push_token is null and platform='android'),
                        count(*) filter(where push_token='invalid'),count(*) filter(where push_token='renewed'),
                        (select status from ws_push_delivery) from app_mobile_devices
                    """)) {
                if (!r.next() || r.getInt(1) != 1 || r.getInt(2) != 2 || r.getInt(3) != 1
                        || !"failed".equals(r.getString(4))) throw new AssertionError("Incorrect token retirement");
            }
            db.rollback();
            System.out.println("Android FCM retirement and renewal isolation PASS");
        }
    }
}
