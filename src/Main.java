import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.security.GeneralSecurityException;
import java.security.Security;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import java.util.Base64;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import nl.martijndwars.webpush.PushService;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.jwt.nimbus.NimbusJwtFactory;

public class Main {
    private static final int MAX_MACHINES = 8;
    private static final int MAX_STUDENTS = 1000;
    private static final int MAX_NOTIFICATIONS = 10000;
    private static final String SESSION_COOKIE = "LAUNDERYPING_SESSION";
    private static final Path DATA_DIRECTORY = Paths.get("data");
    private static final Path MACHINES_FILE = DATA_DIRECTORY.resolve("machines.txt");
    private static final Path STUDENTS_FILE = DATA_DIRECTORY.resolve("students.txt");
    private static final Path NOTIFICATIONS_FILE = DATA_DIRECTORY.resolve("notifications.txt");
    private static final Path PUSH_SUBSCRIPTIONS_FILE =
        DATA_DIRECTORY.resolve("push-subscriptions.txt");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static PushService pushService;

    private static final Laundry[] machines = new Laundry[MAX_MACHINES];
    private static int machineCount;
    private static final Student[] students = new Student[MAX_STUDENTS];
    private static int studentCount;
    private static final LaundryNotification[] notifications =
            new LaundryNotification[MAX_NOTIFICATIONS];
    private static int notificationCount;
    private static long nextNotificationId = 1;
    private static final int MAX_PUSH_SUBSCRIPTIONS = 1000;

private static final PushSubscription[] pushSubscriptions =
        new PushSubscription[MAX_PUSH_SUBSCRIPTIONS];

private static int pushSubscriptionCount;

    public static void main(String[] args) throws Exception {
    Security.addProvider(new BouncyCastleProvider());

    loadData();

        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
        server.createContext("/api/machines", Main::machines);
        server.createContext("/api/register", Main::register);
        server.createContext("/api/register-token", Main::registerToken);
        server.createContext("/api/push/public-key", Main::getPushPublicKey);
        server.createContext("/api/ping", Main::ping);
        server.createContext("/api/collect", Main::collect);
        server.createContext("/api/notifications", Main::getNotifications);
        server.createContext("/api/ai/ask", Main::askAI);
        server.createContext("/", Main::staticFiles);
        server.start();

        System.out.println("LaundryPing server started on port " + port);
        System.out.println("Loaded " + machineCount + " machines, " + studentCount
                + " students and " + notificationCount + " notifications.");
    }

    private abstract static class Laundry {
        private final String ownerName;
        private final int number;

        Laundry(String ownerName, int number) {
            this.ownerName = ownerName;
            this.number = number;
        }

        abstract String getType();

        abstract int getTypicalCycleMinutes();

        String getOwnerName() {
            return ownerName;
        }

        int getNumber() {
            return number;
        }
    }

    private static class Washer extends Laundry {
        Washer(String ownerName, int number) {
            super(ownerName, number);
        }

        @Override
        String getType() {
            return "Washer";
        }

        @Override
        int getTypicalCycleMinutes() {
            return 45;
        }
    }

    private static class Dryer extends Laundry {
        Dryer(String ownerName, int number) {
            super(ownerName, number);
        }

        @Override
        String getType() {
            return "Dryer";
        }

        @Override
        int getTypicalCycleMinutes() {
            return 60;
        }
    }

    private static class Student {
        private final String name;
        private String sessionToken;

        Student(String name, String sessionToken) {
            this.name = name;
            this.sessionToken = sessionToken;
        }
    }
    private static class PushSubscription {
    private final String studentName;
    private final String endpoint;
    private final String p256dh;
    private final String auth;

    PushSubscription(String studentName, String endpoint,
                     String p256dh, String auth) {
        this.studentName = studentName;
        this.endpoint = endpoint;
        this.p256dh = p256dh;
        this.auth = auth;
    }
}
    private static class LaundryNotification {
        private final long id;
        private final String senderName;
        private final String ownerName;
        private final String machineType;
        private final int machineNumber;
        private final long createdAt;
        private final boolean read;

        LaundryNotification(long id, String senderName, String ownerName,
                            String machineType, int machineNumber,
                            long createdAt, boolean read) {
            this.id = id;
            this.senderName = senderName;
            this.ownerName = ownerName;
            this.machineType = machineType;
            this.machineNumber = machineNumber;
            this.createdAt = createdAt;
            this.read = read;
        }
    }

    private static class InvalidMachineException extends Exception {
        InvalidMachineException(String message) {
            super(message);
        }
    }

    private static class MachineOccupiedException extends Exception {
        MachineOccupiedException(String message) {
            super(message);
        }
    }

    private static class DataStorageException extends Exception {
        DataStorageException(String message, Throwable cause) {
            super(message, cause);
        }

        DataStorageException(String message) {
            super(message);
        }
    }

    private static class FormData {
        private final String[] names = new String[16];
        private final String[] values = new String[16];
        private int count;

        String get(String name) {
            for (int i = 0; i < count; i++) {
                if (names[i].equals(name)) {
                    return values[i];
                }
            }
            return "";
        }

        void add(String name, String value) throws InvalidMachineException {
            if (count == names.length) {
                throw new InvalidMachineException("Too many form fields.");
            }
            names[count] = name;
            values[count] = value;
            count++;
        }
    }

    private static void loadData() throws DataStorageException {
        try {
            Files.createDirectories(DATA_DIRECTORY);
            createFileIfMissing(MACHINES_FILE);
            createFileIfMissing(STUDENTS_FILE);
            createFileIfMissing(NOTIFICATIONS_FILE);
            createFileIfMissing(PUSH_SUBSCRIPTIONS_FILE);
            loadPushSubscriptions();
            loadStudents();
            loadMachines();
            loadNotifications();
            saveData();
        } catch (IOException e) {
            throw new DataStorageException("Could not initialise the data files.", e);
        }
    }

    
private static synchronized PushService getPushService()
        throws GeneralSecurityException {

    if (pushService != null) {
        return pushService;
    }

    String publicKey = System.getenv("VAPID_PUBLIC_KEY");
    String privateKey = System.getenv("VAPID_PRIVATE_KEY");
    String subject = System.getenv("VAPID_SUBJECT");

    if (publicKey == null || publicKey.isBlank()
            || privateKey == null || privateKey.isBlank()
            || subject == null || subject.isBlank()) {
        throw new GeneralSecurityException(
                "VAPID environment variables are not configured.");
    }

    pushService = PushService.builder()
        .withVapidPublicKey(publicKey)
        .withVapidPrivateKey(privateKey)
        .withVapidSubject(subject)
        .withJwtFactory(new NimbusJwtFactory())
        .build();

    return pushService;
}


    private static void createFileIfMissing(Path file) throws IOException {
        if (!Files.exists(file)) {
            Files.createFile(file);
        }
    }

    private static void loadStudents() throws DataStorageException {
        try (BufferedReader reader = Files.newBufferedReader(STUDENTS_FILE, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty()) {
                    continue;
                }
                String[] fields = line.split("\\t", -1);
                if (fields.length < 1 || fields.length > 2) {
                    throw new DataStorageException("Invalid student record in students.txt.");
                }
                String name = decode(fields[0]);
                String token = fields.length == 2 && !fields[1].isEmpty()
                        ? fields[1] : newSessionToken();
                if (findStudentByName(name) == null) {
                    addStudent(name, token);
                }
            }
        } catch (IOException | IllegalArgumentException e) {
            throw new DataStorageException("Could not load students from students.txt.", e);
        }
    }

    private static void loadMachines() throws DataStorageException {
        try (BufferedReader reader = Files.newBufferedReader(MACHINES_FILE, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty()) {
                    continue;
                }
                String[] fields = line.split("\\t", -1);
                if (fields.length != 3) {
                    throw new DataStorageException("Invalid machine record in machines.txt.");
                }
                String type = fields[0];
                int number = parseSavedNumber(fields[1], "machines.txt");
                String ownerName = decode(fields[2]);
                validateMachine(type, number);
                if (findMachine(type, number) != null) {
                    throw new DataStorageException("Duplicate machine in machines.txt.");
                }
                if (machineCount == machines.length) {
                    throw new DataStorageException("machines.txt contains too many machines.");
                }
                machines[machineCount++] = createLaundry(type, ownerName, number);
                if (findStudentByName(ownerName) == null) {
                    addStudent(ownerName, newSessionToken());
                }
            }
        } catch (IOException | IllegalArgumentException | InvalidMachineException e) {
            throw new DataStorageException("Could not load machines from machines.txt.", e);
        }
    }

    private static void loadNotifications() throws DataStorageException {
        try (BufferedReader reader =
                     Files.newBufferedReader(NOTIFICATIONS_FILE, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty()) {
                    continue;
                }
                String[] fields = line.split("\\t", -1);
                if (fields.length != 7) {
                    throw new DataStorageException(
                            "Invalid notification record in notifications.txt.");
                }
                if (notificationCount == notifications.length) {
                    throw new DataStorageException(
                            "notifications.txt contains too many records.");
                }
                long id = Long.parseLong(fields[0]);
                String sender = decode(fields[1]);
                String owner = decode(fields[2]);
                String type = fields[3];
                int number = parseSavedNumber(fields[4], "notifications.txt");
                long createdAt = Long.parseLong(fields[5]);
                if (!fields[6].equals("true") && !fields[6].equals("false")) {
                    throw new DataStorageException("Invalid notification read flag.");
                }
                validateMachine(type, number);
                notifications[notificationCount++] = new LaundryNotification(
                        id, sender, owner, type, number, createdAt,
                        Boolean.parseBoolean(fields[6]));
                if (id >= nextNotificationId) {
                    nextNotificationId = id + 1;
                }
            }
        } catch (IOException | IllegalArgumentException | InvalidMachineException e) {
            throw new DataStorageException(
                    "Could not load notifications from notifications.txt.", e);
        }
    }

private static void loadPushSubscriptions()
        throws DataStorageException {

    try (BufferedReader reader = Files.newBufferedReader(
            PUSH_SUBSCRIPTIONS_FILE, StandardCharsets.UTF_8)) {

        String line;

        while ((line = reader.readLine()) != null) {

            if (line.isEmpty()) {
                continue;
            }

            String[] fields = line.split("\\t", -1);

            if (fields.length != 4) {
                throw new DataStorageException(
                        "Invalid push subscription record.");
            }

            if (pushSubscriptionCount == pushSubscriptions.length) {
                throw new DataStorageException(
                        "Push subscription storage is full.");
            }

            String studentName = decode(fields[0]);
            String endpoint = decode(fields[1]);
            String p256dh = decode(fields[2]);
            String auth = decode(fields[3]);

            if (studentName.isEmpty() || endpoint.isEmpty()
                    || p256dh.isEmpty() || auth.isEmpty()) {
                throw new DataStorageException(
                        "Push subscription contains empty fields.");
            }

            pushSubscriptions[pushSubscriptionCount++] =
                    new PushSubscription(
                            studentName, endpoint, p256dh, auth);
        }

    } catch (IOException | IllegalArgumentException e) {

        throw new DataStorageException(
                "Could not load push-subscriptions.txt.", e);
    }
}


    private static int parseSavedNumber(String value, String fileName)
            throws DataStorageException {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new DataStorageException("Invalid machine number in " + fileName + ".", e);
        }
    }

    private static void saveData() throws DataStorageException {
    saveStudents();
    saveMachines();
    saveNotifications();
    savePushSubscriptions();
}

    private static void saveStudents() throws DataStorageException {
        Path temporary = temporaryPath(STUDENTS_FILE);
        try (BufferedWriter writer = newWriter(temporary)) {
            for (int i = 0; i < studentCount; i++) {
                writer.write(encode(students[i].name) + "\t" + students[i].sessionToken);
                writer.newLine();
            }
        } catch (IOException e) {
            throw new DataStorageException("Could not save students.txt.", e);
        }
        replaceFile(temporary, STUDENTS_FILE);
    }

    private static void saveMachines() throws DataStorageException {
        Path temporary = temporaryPath(MACHINES_FILE);
        try (BufferedWriter writer = newWriter(temporary)) {
            for (int i = 0; i < machineCount; i++) {
                Laundry laundry = machines[i];
                writer.write(laundry.getType() + "\t" + laundry.getNumber() + "\t"
                        + encode(laundry.getOwnerName()));
                writer.newLine();
            }
        } catch (IOException e) {
            throw new DataStorageException("Could not save machines.txt.", e);
        }
        replaceFile(temporary, MACHINES_FILE);
    }

    private static void saveNotifications() throws DataStorageException {
        Path temporary = temporaryPath(NOTIFICATIONS_FILE);
        try (BufferedWriter writer = newWriter(temporary)) {
            for (int i = 0; i < notificationCount; i++) {
                LaundryNotification notification = notifications[i];
                writer.write(notification.id + "\t" + encode(notification.senderName) + "\t"
                        + encode(notification.ownerName) + "\t" + notification.machineType
                        + "\t" + notification.machineNumber + "\t"
                        + notification.createdAt + "\t" + notification.read);
                writer.newLine();
            }
        } catch (IOException e) {
            throw new DataStorageException("Could not save notifications.txt.", e);
        }
        replaceFile(temporary, NOTIFICATIONS_FILE);
    }
    
private static void savePushSubscriptions()
        throws DataStorageException {

    Path temporary = temporaryPath(PUSH_SUBSCRIPTIONS_FILE);

    try (BufferedWriter writer = newWriter(temporary)) {

        for (int i = 0; i < pushSubscriptionCount; i++) {
            PushSubscription subscription = pushSubscriptions[i];

            writer.write(
                    encode(subscription.studentName) + "\t"
                    + encode(subscription.endpoint) + "\t"
                    + encode(subscription.p256dh) + "\t"
                    + encode(subscription.auth)
            );

            writer.newLine();
        }

    } catch (IOException e) {
        throw new DataStorageException(
                "Could not save push-subscriptions.txt.", e);
    }

    replaceFile(temporary, PUSH_SUBSCRIPTIONS_FILE);
}

    private static BufferedWriter newWriter(Path file) throws IOException {
        return Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE);
    }

    private static Path temporaryPath(Path file) {
        return file.resolveSibling(file.getFileName() + ".tmp");
    }

    private static void replaceFile(Path temporary, Path destination)
            throws DataStorageException {
        try {
            try {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new DataStorageException("Could not replace " + destination + ".", e);
        }
    }

    private static void restoreFilesAfterFailure(DataStorageException failure) {
        try {
            saveData();
        } catch (DataStorageException restoreFailure) {
            failure.addSuppressed(restoreFailure);
        }
    }

    private static String encode(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String decode(String value) {
        return new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8);
    }

    private static String newSessionToken() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static void validateMachine(String type, int number)
            throws InvalidMachineException {
        if (!"Washer".equals(type) && !"Dryer".equals(type)) {
            throw new InvalidMachineException("Choose a washer or dryer.");
        }
        if (number < 1 || number > 4) {
            throw new InvalidMachineException("Machine number must be from 1 to 4.");
        }
    }

    private static Laundry createLaundry(String type, String ownerName, int number)
            throws InvalidMachineException {
        validateMachine(type, number);
        if ("Washer".equals(type)) {
            return new Washer(ownerName, number);
        }
        if ("Dryer".equals(type)) {
            return new Dryer(ownerName, number);
        }
        throw new InvalidMachineException("Choose a washer or dryer.");
    }

    private static Laundry findMachine(String type, int number) {
        for (int i = 0; i < machineCount; i++) {
            if (machines[i].getType().equals(type) && machines[i].getNumber() == number) {
                return machines[i];
            }
        }
        return null;
    }

    private static Student findStudentByName(String name) {
        for (int i = 0; i < studentCount; i++) {
            if (students[i].name.equalsIgnoreCase(name)) {
                return students[i];
            }
        }
        return null;
    }

    private static Student findStudentByToken(String token) {
        if (token == null || token.isEmpty()) {
            return null;
        }
        for (int i = 0; i < studentCount; i++) {
            if (students[i].sessionToken.equals(token)) {
                return students[i];
            }
        }
        return null;
    }

    private static Student addStudent(String name, String token)
            throws DataStorageException {
        if (studentCount == students.length) {
            throw new DataStorageException("Student storage is full.");
        }
        Student student = new Student(name, token);
        students[studentCount++] = student;
        return student;
    }

    private static Student getRequestStudent(HttpExchange exchange) {
        String cookieHeader = exchange.getRequestHeaders().getFirst("Cookie");
        if (cookieHeader == null) {
            return null;
        }
        String[] cookies = cookieHeader.split(";");
        for (int i = 0; i < cookies.length; i++) {
            String cookie = cookies[i].trim();
            String prefix = SESSION_COOKIE + "=";
            if (cookie.startsWith(prefix)) {
                return findStudentByToken(cookie.substring(prefix.length()));
            }
        }
        return null;
    }

    private static FormData readForm(HttpExchange exchange)
            throws IOException, InvalidMachineException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        FormData data = new FormData();
        if (body.isEmpty()) {
            return data;
        }
        try {
            String[] pairs = body.split("&");
            for (int i = 0; i < pairs.length; i++) {
                String[] pair = pairs[i].split("=", 2);
                String name = URLDecoder.decode(pair[0], StandardCharsets.UTF_8);
                String value = pair.length == 2
                        ? URLDecoder.decode(pair[1], StandardCharsets.UTF_8) : "";
                data.add(name, value);
            }
        } catch (IllegalArgumentException e) {
            throw new InvalidMachineException("Form data is invalid.");
        }
        return data;
    }

    private static void machines(HttpExchange exchange) throws IOException {
        StringBuilder result = new StringBuilder("[");
        boolean first = true;
        for (int typeIndex = 0; typeIndex < 2; typeIndex++) {
            String type = typeIndex == 0 ? "Washer" : "Dryer";
            for (int number = 1; number <= 4; number++) {
                Laundry laundry = findMachine(type, number);
                if (!first) {
                    result.append(",");
                }
                first = false;
                result.append("{\"type\":\"").append(type)
                        .append("\",\"number\":").append(number)
                        .append(",\"occupied\":").append(laundry != null)
                        .append(",\"name\":\"")
                        .append(laundry == null ? "" : jsonEscape(laundry.getOwnerName()))
                        .append("\",\"typicalCycleMinutes\":")
                        .append(laundry == null
                                ? typicalCycleMinutes(type) : laundry.getTypicalCycleMinutes())
                        .append("}");
            }
        }
        sendJson(exchange, 200, result.append("]").toString());
    }

    private static int typicalCycleMinutes(String type) {
        if ("Washer".equals(type)) {
            return new Washer("", 0).getTypicalCycleMinutes();
        }
        return new Dryer("", 0).getTypicalCycleMinutes();
    }

    
private static void register(HttpExchange exchange) throws IOException {
    int oldMachineCount = machineCount;
    int oldStudentCount = studentCount;
    boolean changed = false;
    Student existingStudent = null;
    String oldToken = null;

    try {
        FormData form = readForm(exchange);

        String name = form.get("name").trim();
        String type = form.get("type");
        int number = parseNumber(form.get("number"));

        if (name.isEmpty() || name.length() > 40) {
            throw new InvalidMachineException(
                    "Enter a name of up to 40 characters.");
        }

        validateMachine(type, number);

        existingStudent = findStudentByName(name);
        Laundry selectedMachine = findMachine(type, number);

        // Recover the session if this machine already belongs to this student.
        if (selectedMachine != null) {
            if (selectedMachine.getOwnerName().equalsIgnoreCase(name)
                    && existingStudent != null) {

                oldToken = existingStudent.sessionToken;
                existingStudent.sessionToken = newSessionToken();

                changed = true;
                saveData();

                exchange.getResponseHeaders().add("Set-Cookie",
                        SESSION_COOKIE + "=" + existingStudent.sessionToken
                                + "; Path=/; HttpOnly; SameSite=Lax");

                sendJson(exchange, 200,
                        "{\"message\":\"Session restored successfully! "
                                + "You can now collect your laundry.\"}");
                return;
            }

            throw new MachineOccupiedException(
                    "That machine is already occupied.");
        }

        if (machineCount == machines.length) {
            throw new DataStorageException("Machine storage is full.");
        }

        if (existingStudent == null) {
            existingStudent = addStudent(name, newSessionToken());
        } else {
            oldToken = existingStudent.sessionToken;
            existingStudent.sessionToken = newSessionToken();
        }

        machines[machineCount++] = createLaundry(type, name, number);
        changed = true;
        saveData();

        exchange.getResponseHeaders().add("Set-Cookie",
                SESSION_COOKIE + "=" + existingStudent.sessionToken
                        + "; Path=/; HttpOnly; SameSite=Lax");

        sendJson(exchange, 200,
                "{\"message\":\"Laundry registered successfully!\"}");

    } catch (InvalidMachineException e) {
        sendJson(exchange, 400, jsonMessage(e.getMessage()));

    } catch (MachineOccupiedException e) {
        sendJson(exchange, 409, jsonMessage(e.getMessage()));

    } catch (DataStorageException e) {
        if (changed) {
            machineCount = oldMachineCount;

            if (oldMachineCount < machines.length) {
                machines[oldMachineCount] = null;
            }

            if (oldStudentCount < studentCount) {
                students[oldStudentCount] = null;
                studentCount = oldStudentCount;
            } else if (existingStudent != null) {
                existingStudent.sessionToken = oldToken;
            }

            restoreFilesAfterFailure(e);
        }

        e.printStackTrace();
        sendJson(exchange, 500, jsonMessage(e.getMessage()));
    }
}


    
private static void ping(HttpExchange exchange) throws IOException {
    int oldNotificationCount = notificationCount;
    long oldNextId = nextNotificationId;
    boolean changed = false;

    try {
        FormData form = readForm(exchange);

        String senderName = form.get("name").trim();
        String type = form.get("type");
        int number = parseNumber(form.get("number"));

        if (senderName.isEmpty() || senderName.length() > 40) {
            throw new InvalidMachineException(
                    "Enter your name (maximum 40 characters).");
        }

        validateMachine(type, number);

        Laundry laundry = findMachine(type, number);

        if (laundry == null) {
            sendJson(exchange, 404,
                    "{\"message\":\"This machine is available. Nobody to ping!\"}");
            return;
        }

        if (senderName.equalsIgnoreCase(laundry.getOwnerName())) {
            sendJson(exchange, 400,
                    "{\"message\":\"You cannot ping your own laundry.\"}");
            return;
        }

        if (notificationCount == notifications.length) {
            throw new DataStorageException("Notification storage is full.");
        }

        notifications[notificationCount++] = new LaundryNotification(
                nextNotificationId++, senderName, laundry.getOwnerName(),
                type, number, System.currentTimeMillis(), false);

        changed = true;
saveData();

// Send browser push notification to the laundry owner.
sendPushToStudent(
        laundry.getOwnerName(), senderName, type, number);

sendJson(exchange, 200,
                "{\"message\":\"Ping sent to "
                        + jsonEscape(laundry.getOwnerName()) + "!\"}");

    } catch (InvalidMachineException e) {
        sendJson(exchange, 400, jsonMessage(e.getMessage()));

    } catch (DataStorageException e) {
        if (changed) {
            notifications[oldNotificationCount] = null;
            notificationCount = oldNotificationCount;
            nextNotificationId = oldNextId;
            restoreFilesAfterFailure(e);
        }

        e.printStackTrace();
        sendJson(exchange, 500, jsonMessage(e.getMessage()));
    }
}

   
private static void sendPushToStudent(
        String ownerName, String senderName,
        String type, int number) {

    try {
        PushService service = getPushService();

        String payload = "{"
                + "\"title\":\"LaundryPing\","
                + "\"body\":\"" + jsonEscape(senderName)
                + " is waiting for you to collect your "
                + jsonEscape(type) + " #" + number + "!\""
                + "}";

        System.out.println("Push subscriptions saved: "
        + pushSubscriptionCount);
System.out.println("Looking for laundry owner: " + ownerName);

for (int i = 0; i < pushSubscriptionCount; i++) {
    PushSubscription subscription = pushSubscriptions[i];

    System.out.println("Checking subscription for: "
            + subscription.studentName);

    if (!subscription.studentName.equalsIgnoreCase(ownerName)) {
        continue;
    }

    System.out.println("Matching push subscription found!");

            try {
                Notification notification = Notification.builder()
                        .endpoint(subscription.endpoint)
                        .userPublicKey(subscription.p256dh)
                        .userAuth(subscription.auth)
                        .payload(payload)
                        .ttl(3600)
                        .build();

                System.out.println("Sending push now...");

try {
    var response = service.send(notification);
    System.out.println("Push response: HTTP " + response.statusCode());
} catch (Exception e) {
    System.err.println("PUSH SENDING FAILED:");
    e.printStackTrace();
}

            } catch (Exception e) {
                System.err.println(
                        "Could not send push notification to "
                        + ownerName);
                e.printStackTrace();
            }
        }

    } catch (Exception e) {
        System.err.println("Browser push service is unavailable.");
        e.printStackTrace();
    }
}



    private static void collect(HttpExchange exchange) throws IOException {
        Student requester = getRequestStudent(exchange);
        if (requester == null) {
            sendJson(exchange, 401, "{\"message\":\"Register your laundry first.\"}");
            return;
        }

        boolean changed = false;
        int machineIndex = -1;
        Laundry removedMachine = null;
        try {
            FormData form = readForm(exchange);
            String type = form.get("type");
            int number = parseNumber(form.get("number"));
            validateMachine(type, number);
            Laundry laundry = findMachine(type, number);
            if (laundry == null) {
                sendJson(exchange, 404,
                        "{\"message\":\"This machine is already available.\"}");
                return;
            }
            if (!requester.name.equalsIgnoreCase(laundry.getOwnerName())) {
                sendJson(exchange, 403,
                        "{\"message\":\"You can only collect your own laundry.\"}");
                return;
            }

            removedMachine = laundry;
            for (int i = 0; i < machineCount; i++) {
                if (machines[i] == laundry) {
                    machineIndex = i;
                    break;
                }
            }
            for (int i = machineIndex; i < machineCount - 1; i++) {
                machines[i] = machines[i + 1];
            }
            machines[--machineCount] = null;
            changed = true;
            saveData();
            sendJson(exchange, 200,
                    "{\"message\":\"Laundry collected. Machine is now available!\"}");
        } catch (InvalidMachineException e) {
            sendJson(exchange, 400, jsonMessage(e.getMessage()));
        } catch (DataStorageException e) {
            if (changed) {
                for (int i = machineCount; i > machineIndex; i--) {
                    machines[i] = machines[i - 1];
                }
                machines[machineIndex] = removedMachine;
                machineCount++;
                restoreFilesAfterFailure(e);
            }
            e.printStackTrace();
            sendJson(exchange, 500, jsonMessage(e.getMessage()));
        }
    }

    private static void getNotifications(HttpExchange exchange) throws IOException {
        Student requester = getRequestStudent(exchange);
        if (requester == null) {
            sendJson(exchange, 401, "{\"message\":\"Register your laundry first.\"}");
            return;
        }

        StringBuilder result = new StringBuilder("[");
        boolean first = true;
        for (int i = 0; i < notificationCount; i++) {
            LaundryNotification notification = notifications[i];
            if (!notification.ownerName.equalsIgnoreCase(requester.name)) {
                continue;
            }
            if (!first) {
                result.append(",");
            }
            first = false;
            String message = notification.senderName + " pinged you about "
                    + notification.machineType + " " + notification.machineNumber + ".";
            result.append("{\"id\":\"").append(notification.id)
                    .append("\",\"title\":\"LaundryPing\",\"message\":\"")
                    .append(jsonEscape(message))
                    .append("\",\"machineType\":\"").append(notification.machineType)
                    .append("\",\"machineNumber\":").append(notification.machineNumber)
                    .append(",\"read\":").append(notification.read)
                    .append(",\"createdAt\":").append(notification.createdAt)
                    .append("}");
        }
        sendJson(exchange, 200, result.append("]").toString());
    }

    
private static void registerToken(HttpExchange exchange) throws IOException {

    if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
        sendJson(exchange, 405,
                "{\"message\":\"POST method required.\"}");
        return;
    }

    Student student = getRequestStudent(exchange);

    if (student == null) {
        sendJson(exchange, 401,
                "{\"message\":\"Please register or log in first.\"}");
        return;
    }

    String body = new String(
            exchange.getRequestBody().readAllBytes(),
            StandardCharsets.UTF_8
    );

    String endpoint = extractJsonField(body, "endpoint");
    String p256dh = extractJsonField(body, "p256dh");
    String auth = extractJsonField(body, "auth");

    if (endpoint == null || p256dh == null || auth == null
            || endpoint.isBlank() || p256dh.isBlank() || auth.isBlank()) {
        sendJson(exchange, 400,
                "{\"message\":\"Invalid push subscription.\"}");
        return;
    }

    try {
        URI.create(endpoint);
        Base64.getUrlDecoder().decode(p256dh);
        Base64.getUrlDecoder().decode(auth);
    } catch (IllegalArgumentException e) {
        sendJson(exchange, 400,
                "{\"message\":\"Invalid subscription data.\"}");
        return;
    }

    int existingIndex = -1;

    for (int i = 0; i < pushSubscriptionCount; i++) {
        if (pushSubscriptions[i].studentName.equals(student.name)) {
            existingIndex = i;
            break;
        }
    }

    if (existingIndex == -1
            && pushSubscriptionCount == pushSubscriptions.length) {
        sendJson(exchange, 507,
                "{\"message\":\"Push subscription storage is full.\"}");
        return;
    }

    PushSubscription subscription =
            new PushSubscription(student.name, endpoint, p256dh, auth);

    if (existingIndex >= 0) {
        pushSubscriptions[existingIndex] = subscription;
    } else {
        pushSubscriptions[pushSubscriptionCount++] = subscription;
    }

    try {
        savePushSubscriptions();
    } catch (DataStorageException e) {
        sendJson(exchange, 500,
                "{\"message\":\"Could not save push subscription.\"}");
        return;
    }

    sendJson(exchange, 200,
            "{\"message\":\"Push subscription registered successfully.\"}");
}

private static void getPushPublicKey(HttpExchange exchange)
        throws IOException {

    if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
        sendJson(exchange, 405,
                "{\"message\":\"GET method required.\"}");
        return;
    }

    String publicKey = System.getenv("VAPID_PUBLIC_KEY");

    if (publicKey == null || publicKey.isBlank()) {
        sendJson(exchange, 500,
                "{\"message\":\"Push notifications are not configured.\"}");
        return;
    }

    sendJson(exchange, 200,
            "{\"publicKey\":\"" + jsonEscape(publicKey) + "\"}");
}

    
    // ==========================================
    // LAUNDERYPING AI ASSISTANT - GEMINI API
    // ==========================================

    private static void askAI(HttpExchange exchange) throws IOException {

        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405,
                    "{\"message\":\"Only POST requests are allowed.\"}");
            return;
        }

        String apiKey = System.getenv("GEMINI_API_KEY");

        if (apiKey == null || apiKey.trim().isEmpty()) {
            sendJson(exchange, 500,
                    "{\"message\":\"AI API key is not configured.\"}");
            return;
        }

        try {
            String requestBody = new String(
                    exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8);

            if (requestBody.length() > 2000) {
                sendJson(exchange, 400,
                        "{\"message\":\"Question is too long.\"}");
                return;
            }

            String question = extractJsonField(requestBody, "question");

            if (question == null || question.trim().isEmpty()) {
                sendJson(exchange, 400,
                        "{\"message\":\"Please select a question.\"}");
                return;
            }

            // Only allow questions provided in the FAQ.
            String[] allowedQuestions = {
                "How do I register my laundry?",
                "What happens if I close my browser?",
                "How do I ping another student?",
                "How will I know if someone pings me?",
                "How do I collect my laundry?",
                "Why can't I collect someone else's laundry?",
                "What should I do if my machine is already occupied?"
            };

            boolean allowed = false;

            for (int i = 0; i < allowedQuestions.length; i++) {
                if (allowedQuestions[i].equals(question)) {
                    allowed = true;
                    break;
                }
            }

            if (!allowed) {
                sendJson(exchange, 400,
                        "{\"message\":\"Please select a valid FAQ question.\"}");
                return;
            }

            String instructions =
                    "You are LaundryPing AI, an assistant for a residential "
                    + "college laundry management website. Answer only questions "
                    + "about how to use LaundryPing. Be friendly, clear and concise. "
                    + "Use simple language. Do not invent features. "
                    + "Students register a washer or dryer using their name and "
                    + "machine number. The machine board displays availability. "
                    + "Students can ping another student's occupied machine by "
                    + "entering their own name and selecting the machine. "
                    + "The machine owner can see notifications. Only the owner "
                    + "can collect their own laundry. Registration creates a "
                    + "browser session. If the browser session is lost, the "
                    + "student can restore it by registering again with the same "
                    + "name and original occupied machine. "
                    + "The current website stores data in text files. "
                    + "Browser push notifications are not implemented yet. "
                    + "If you do not know an answer, say so honestly.";

            String prompt = "{"
                    + "\"systemInstruction\":{\"parts\":[{\"text\":\""
                    + escapeJson(instructions) + "\"}]},"
                    + "\"contents\":[{\"parts\":[{\"text\":\""
                    + escapeJson(question) + "\"}]}],"
                    + "\"generationConfig\":{\"temperature\":0.3,"
                    + "\"maxOutputTokens\":400}"
                    + "}";

            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(15))
                    .build();

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(
                            "https://generativelanguage.googleapis.com/v1beta/"
                            + "models/gemini-3.5-flash-lite:generateContent"))
                    .timeout(Duration.ofSeconds(45))
                    .header("Content-Type", "application/json")
                    .header("x-goog-api-key", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(
                            prompt, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = client.send(
                    request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            if (response.statusCode() != 200) {
    System.err.println("Gemini API HTTP status: "
            + response.statusCode());

    System.err.println("Gemini API error response: "
            + response.body());

    sendJson(exchange, 502,
            "{\"message\":\"The AI service could not answer "
            + "right now. Please check the server terminal.\"}");
    return;
}

            String answer = extractJsonField(response.body(), "text");

            if (answer == null || answer.trim().isEmpty()) {
                sendJson(exchange, 502,
                        "{\"message\":\"The AI returned an empty answer.\"}");
                return;
            }

            sendJson(exchange, 200,
                    "{\"answer\":\"" + escapeJson(answer) + "\"}");

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            sendJson(exchange, 503,
                    "{\"message\":\"The AI request was interrupted.\"}");

        } catch (Exception e) {
            e.printStackTrace();
            sendJson(exchange, 500,
                    "{\"message\":\"An error occurred while contacting the AI.\"}");
        }
    }

    // Extracts a JSON string field without an external JSON library.
    private static String extractJsonField(String json, String field) {

        String search = "\"" + field + "\"";
        int position = json.indexOf(search);

        if (position < 0) {
            return null;
        }

        position = json.indexOf(':', position + search.length());

        if (position < 0) {
            return null;
        }

        position++;

        while (position < json.length()
                && Character.isWhitespace(json.charAt(position))) {
            position++;
        }

        if (position >= json.length() || json.charAt(position) != '"') {
            return null;
        }

        StringBuilder result = new StringBuilder();
        position++;

        while (position < json.length()) {
            char c = json.charAt(position++);

            if (c == '"') {
                return result.toString();
            }

            if (c == '\\') {
                if (position >= json.length()) {
                    return null;
                }

                char escaped = json.charAt(position++);

                switch (escaped) {
                    case '"': result.append('"'); break;
                    case '\\': result.append('\\'); break;
                    case '/': result.append('/'); break;
                    case 'b': result.append('\b'); break;
                    case 'f': result.append('\f'); break;
                    case 'n': result.append('\n'); break;
                    case 'r': result.append('\r'); break;
                    case 't': result.append('\t'); break;

                    case 'u':
                        if (position + 4 > json.length()) {
                            return null;
                        }
                        try {
                            result.append((char) Integer.parseInt(
                                    json.substring(position, position + 4), 16));
                        } catch (NumberFormatException e) {
                            return null;
                        }
                        position += 4;
                        break;

                    default:
                        return null;
                }
            } else {
                result.append(c);
            }
        }

        return null;
    }

    // Escapes text before placing it inside JSON.
    private static String escapeJson(String value) {

        StringBuilder result = new StringBuilder();

        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);

            switch (c) {
                case '"': result.append("\\\""); break;
                case '\\': result.append("\\\\"); break;
                case '\n': result.append("\\n"); break;
                case '\r': result.append("\\r"); break;
                case '\t': result.append("\\t"); break;
                case '\b': result.append("\\b"); break;
                case '\f': result.append("\\f"); break;

                default:
                    if (c < 32) {
                        result.append(String.format("\\u%04x", (int) c));
                    } else {
                        result.append(c);
                    }
            }
        }

        return result.toString();
    }

    private static int parseNumber(String value) throws InvalidMachineException {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new InvalidMachineException("Enter a valid machine number.");
        }
    }

    private static String jsonMessage(String message) {
        return "{\"message\":\"" + jsonEscape(message) + "\"}";
    }

    private static String jsonEscape(String value) {
        return value.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", " ")
                .replace("\r", " ");
    }

    private static void sendJson(HttpExchange exchange, int status, String body)
            throws IOException {
        byte[] response = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, response.length);
        exchange.getResponseBody().write(response);
        exchange.close();
    }

    private static void staticFiles(HttpExchange exchange) throws IOException {
        String requestPath = exchange.getRequestURI().getPath();
        if (requestPath.equals("/")) {
            requestPath = "/index.html";
        }
        Path root = Paths.get("public").toAbsolutePath().normalize();
        Path file = root.resolve(requestPath.substring(1)).normalize();
        if (!file.startsWith(root) || !Files.exists(file) || Files.isDirectory(file)) {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }
        String contentType;

if (requestPath.endsWith(".css")) {
    contentType = "text/css; charset=utf-8";
} else if (requestPath.endsWith(".js")) {
    contentType = "application/javascript; charset=utf-8";
} else if (requestPath.endsWith(".json")) {
    contentType = "application/json; charset=utf-8";
} else {
    contentType = "text/html; charset=utf-8";
}
        byte[] body = Files.readAllBytes(file);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }
}
