import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.Message;
import com.google.firebase.messaging.Notification;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseToken;
import com.google.cloud.firestore.Firestore;
import com.google.firebase.cloud.FirestoreClient;

public class Main {

static class Laundry {
    private String name;
    private String type;
    private String ownerUid;
    private int number;

    public Laundry() {
    }

    public Laundry(String name, String type, int number, String ownerUid) {
        this.name = name;
        this.type = type;
        this.number = number;
        this.ownerUid = ownerUid;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getOwnerUid() {
        return ownerUid;
    }

    public void setOwnerUid(String ownerUid) {
        this.ownerUid = ownerUid;
    }

    public int getNumber() {
        return number;
    }

    public void setNumber(int number) {
        this.number = number;
    }
}

 static Firestore db;

public static void main(String[] args) throws Exception {

    if (FirebaseApp.getApps().isEmpty()) {
        FirebaseOptions options = FirebaseOptions.builder()
                .setCredentials(GoogleCredentials.getApplicationDefault())
                .build();

        FirebaseApp.initializeApp(options);
        System.out.println("Firebase connected successfully!");
    }

    db = FirestoreClient.getFirestore();
    System.out.println("Firestore database ready!");

    int port = Integer.parseInt(
            System.getenv().getOrDefault("PORT", "8080")
    );

    HttpServer s = HttpServer.create(
            new InetSocketAddress("0.0.0.0", port), 0
    );

    s.createContext("/api/machines", Main::machines);
    s.createContext("/api/register", Main::register);
    s.createContext("/api/register-token", Main::registerToken);
    s.createContext("/api/ping", Main::ping);
    s.createContext("/api/collect", Main::collect);
    s.createContext("/api/notifications", Main::notifications);
    s.createContext("/", Main::staticFiles);

    s.start();

    System.out.println(
            "LaundryPing server started on port " + port + " (stop with Ctrl+C)"
    );
}
 static FirebaseToken verifyUser(HttpExchange e) throws IOException {
    String header = e.getRequestHeaders().getFirst("Authorization");

    if (header == null || !header.startsWith("Bearer ")) {
        return null;
    }

    String token = header.substring(7);

    try {
        return FirebaseAuth.getInstance().verifyIdToken(token);
    } catch (Exception ex) {
        return null;
    }
}
static Firestore getDb() {
    return FirestoreClient.getFirestore();
}



static Laundry find(String t, int n) {
    try {
        var snapshot = db.collection("machines")
                .document(t + "_" + n)
                .get()
                .get();

        if (!snapshot.exists()) {
            return null;
        }

        String name = snapshot.getString("name");
        String type = snapshot.getString("type");
        String ownerUid = snapshot.getString("ownerUid");
        Long number = snapshot.getLong("number");

        if (name == null || type == null ||
                ownerUid == null || number == null) {
            throw new RuntimeException("Machine document has missing fields.");
        }

        return new Laundry(name, type, number.intValue(), ownerUid);

    } catch (Exception e) {
        throw new RuntimeException("Failed to retrieve machine from Firestore.", e);
    }
}

 static Map<String,String> form(HttpExchange e)throws IOException{
  String b=new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8); Map<String,String> m=new HashMap<>();
  for(String p:b.split("&")){String[] a=p.split("=",2);if(a.length==2)m.put(URLDecoder.decode(a[0],StandardCharsets.UTF_8),URLDecoder.decode(a[1],StandardCharsets.UTF_8));}return m;
 }
 static int num(Map<String,String> m){try{return Integer.parseInt(m.getOrDefault("number","0"));}catch(Exception e){return 0;}}
 static String esc(String x){return x.replace("\\","\\\\").replace("\"","\\\"").replace("\n"," ").replace("\r"," ");}
 static void json(HttpExchange e,int c,String b)throws IOException{byte[] a=b.getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");e.sendResponseHeaders(c,a.length);e.getResponseBody().write(a);e.close();}
 
static void machines(HttpExchange e) throws IOException {
    try {
        StringBuilder b = new StringBuilder("[");
        boolean first = true;

        for (String t : new String[]{"Washer", "Dryer"}) {
            for (int n = 1; n <= 4; n++) {
                Laundry x = find(t, n);

                if (!first) {
                    b.append(",");
                }
                first = false;

                b.append("{\"type\":\"").append(t)
                 .append("\",\"number\":").append(n)
                 .append(",\"occupied\":").append(x != null)
                 .append(",\"name\":\"")
                 .append(x == null ? "" : esc(x.name))
                 .append("\"}");
            }
        }

        json(e, 200, b.append("]").toString());

    } catch (Exception ex) {
        ex.printStackTrace();
        json(e, 500, "{\"message\":\"Could not retrieve machines.\"}");
    }
}


static void register(HttpExchange e) throws IOException {
    FirebaseToken user = verifyUser(e);

    if (user == null) {
        json(e, 401, "{\"message\":\"Please log in first.\"}");
        return;
    }

    Map<String, String> m = form(e);
    String name = m.getOrDefault("name", "").trim();
    String t = m.getOrDefault("type", "");
    int n = num(m);

    if (name.isEmpty() || !(t.equals("Washer") || t.equals("Dryer"))
            || n < 1 || n > 4) {
        json(e, 400, "{\"message\":\"Enter a name and choose a valid machine.\"}");
        return;
    }

    try {
        if (find(t, n) != null) {
            json(e, 409, "{\"message\":\"That machine is already occupied.\"}");
            return;
        }

        Map<String, Object> machine = new HashMap<>();
        machine.put("name", name);
        machine.put("type", t);
        machine.put("number", n);
        machine.put("ownerUid", user.getUid());

        db.collection("machines")
                .document(t + "_" + n)
                .set(machine)
                .get();

        json(e, 200, "{\"message\":\"Laundry registered successfully!\"}");

    } catch (Exception ex) {
        ex.printStackTrace();
        json(e, 500, "{\"message\":\"Could not register laundry.\"}");
    }
} 
static boolean sendNotification(String deviceToken, String ownerName,
                                String machineType, int machineNumber) {
    try {
        Message message = Message.builder()
                .setToken(deviceToken)
                .setNotification(Notification.builder()
                        .setTitle("LaundryPing")
                        .setBody("Hi " + ownerName
                                + "! Someone has pinged you about "
                                + machineType + " " + machineNumber + ".")
                        .build())
                .build();

        FirebaseMessaging.getInstance().send(message);
        System.out.println("Notification sent successfully!");

        return true;

    } catch (Exception ex) {
        System.out.println("Notification failed: " + ex.getMessage());
        return false;
    }
}

static void registerToken(HttpExchange e) throws IOException {
    FirebaseToken user = verifyUser(e);

    if (user == null) {
        json(e, 401, "{\"message\":\"Please log in first.\"}");
        return;
    }

    Map<String, String> m = form(e);
    String token = m.getOrDefault("token", "").trim();

    if (token.isEmpty()) {
        json(e, 400, "{\"message\":\"Notification token is missing.\"}");
        return;
    }

    try {
        Map<String, Object> data = new HashMap<>();
        data.put("fcmToken", token);

        db.collection("users")
                .document(user.getUid())
                .set(data, com.google.cloud.firestore.SetOptions.merge())
                .get();

        json(e, 200, "{\"message\":\"Notification device registered!\"}");

    } catch (Exception ex) {
        ex.printStackTrace();
        json(e, 500, "{\"message\":\"Could not register notification device.\"}");
    }
}

static void ping(HttpExchange e) throws IOException {
    FirebaseToken user = verifyUser(e);

    if (user == null) {
        json(e, 401, "{\"message\":\"Please log in first.\"}");
        return;
    }

    Map<String, String> m = form(e);
    String t = m.getOrDefault("type", "");
    int n = num(m);

    if (!(t.equals("Washer") || t.equals("Dryer")) || n < 1 || n > 4) {
        json(e, 400, "{\"message\":\"Invalid machine selection.\"}");
        return;
    }

    try {
        Laundry x = find(t, n);

        if (x == null) {
            json(e, 404, "{\"message\":\"This machine is available. Nobody to ping!\"}");
            return;
        }

        if (x.ownerUid.equals(user.getUid())) {
            json(e, 400, "{\"message\":\"You cannot ping your own laundry.\"}");
            return;
        }

        var owner = db.collection("users")
        .document(x.ownerUid)
        .get()
        .get();

// Save in-app notification
Map<String, Object> notification = new HashMap<>();
notification.put("ownerUid", x.ownerUid);
notification.put("fromUid", user.getUid());
notification.put("title", "LaundryPing");
notification.put("message", "Someone has pinged you about "
        + t + " " + n + ".");
notification.put("machineType", t);
notification.put("machineNumber", n);
notification.put("read", false);
notification.put("createdAt", System.currentTimeMillis());

db.collection("notifications")
        .add(notification)
        .get();

// Get the owner's push notification token
String token = owner.getString("fcmToken");

        if (token == null || token.isEmpty()) {
            json(e, 400, "{\"message\":\"This student has not enabled notifications yet.\"}");
            return;
        }

// Send the actual phone/browser push notification
boolean sent = sendNotification(token, x.name, t, n);

        if (!sent) {
            json(e, 500, "{\"message\":\"Notification could not be sent.\"}");
            return;
        }

        json(e, 200, "{\"message\":\"Ping sent to " + esc(x.name) + "!\"}");

    } catch (Exception ex) {
        ex.printStackTrace();
        json(e, 500, "{\"message\":\"Could not send ping.\"}");
    }
}
static void notifications(HttpExchange e) throws IOException {

    FirebaseToken user = verifyUser(e);

    if (user == null) {
        json(e, 401, "{\"message\":\"Please log in first.\"}");
        return;
    }

    try {
        var snapshot = db.collection("notifications")
                .whereEqualTo("ownerUid", user.getUid())
                .get()
                .get();

        StringBuilder result = new StringBuilder("[");

        boolean first = true;

        for (var doc : snapshot.getDocuments()) {

            if (!first) {
                result.append(",");
            }

            first = false;

            result.append("{")
                    .append("\"id\":\"").append(esc(doc.getId())).append("\",")
                    .append("\"title\":\"").append(esc(doc.getString("title"))).append("\",")
                    .append("\"message\":\"").append(esc(doc.getString("message"))).append("\",")
                    .append("\"machineType\":\"").append(esc(doc.getString("machineType"))).append("\",")
                    .append("\"machineNumber\":").append(doc.getLong("machineNumber")).append(",")
                    .append("\"read\":").append(doc.getBoolean("read")).append(",")
                    .append("\"createdAt\":").append(doc.getLong("createdAt"))
                    .append("}");
        }

        result.append("]");

        json(e, 200, result.toString());

    } catch (Exception ex) {
        ex.printStackTrace();
        json(e, 500, "{\"message\":\"Could not retrieve notifications.\"}");
    }
}
static void collect(HttpExchange e) throws IOException {
    FirebaseToken user = verifyUser(e);

    if (user == null) {
        json(e, 401, "{\"message\":\"Please log in first.\"}");
        return;
    }

    Map<String, String> m = form(e);
    String t = m.getOrDefault("type", "");
    int n = num(m);

    if (!(t.equals("Washer") || t.equals("Dryer")) || n < 1 || n > 4) {
        json(e, 400, "{\"message\":\"Invalid machine selection.\"}");
        return;
    }

    try {
        Laundry x = find(t, n);

        if (x == null) {
            json(e, 404, "{\"message\":\"This machine is already available.\"}");
            return;
        }

        if (!x.ownerUid.equals(user.getUid())) {
            json(e, 403, "{\"message\":\"You can only collect your own laundry.\"}");
            return;
        }

        db.collection("machines")
                .document(t + "_" + n)
                .delete()
                .get();

        json(e, 200, "{\"message\":\"Laundry collected. Machine is now available!\"}");

    } catch (Exception ex) {
        ex.printStackTrace();
        json(e, 500, "{\"message\":\"Could not collect laundry.\"}");
    }
}

 static void staticFiles(HttpExchange e)throws IOException{
  String p=e.getRequestURI().getPath();if(p.equals("/"))p="/index.html";Path root=Paths.get("public").toAbsolutePath().normalize(),f=root.resolve(p.substring(1)).normalize();
  if(!f.startsWith(root)||!Files.exists(f)||Files.isDirectory(f)){e.sendResponseHeaders(404,-1);e.close();return;}
  String ct=p.endsWith(".css")?"text/css; charset=utf-8":p.endsWith(".js")?"application/javascript; charset=utf-8":"text/html; charset=utf-8";
  byte[] b=Files.readAllBytes(f);e.getResponseHeaders().set("Content-Type",ct);e.sendResponseHeaders(200,b.length);e.getResponseBody().write(b);e.close();
 }
}
