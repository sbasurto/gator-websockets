package gator.websockets.realtime;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Set;

/** Sends wake-up notifications through FCM HTTP v1 using ADC. */
final class FcmPushSender {
    private static final String SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
    private final GoogleCredentials credentials;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final URI endpoint;

    FcmPushSender(String projectId) throws Exception {
        if(!projectId.matches("[a-z0-9][a-z0-9-]{4,61}[a-z0-9]")) {
            throw new IllegalArgumentException("Invalid FCM project id");
        }
        endpoint = URI.create("https://fcm.googleapis.com/v1/projects/" + projectId + "/messages:send");
        credentials = GoogleCredentials.getApplicationDefault().createScoped(Set.of(SCOPE));
    }

    Result send(String token, String payload) {
        try {
            credentials.refreshIfExpired();
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Bearer " + credentials.getAccessToken().getTokenValue())
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(request(token, payload).toString(), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if(response.statusCode() >= 200 && response.statusCode() < 300) return new Result(true, false, null);
            String body = response.body() == null ? "" : response.body();
            return failure(response.statusCode(), body);
        } catch(Exception error) {
            return new Result(false, false, error.getClass().getSimpleName());
        }
    }

    static JsonObject request(String token, String encodedPayload) {
        JsonObject source = JsonParser.parseString(encodedPayload).getAsJsonObject();
        JsonObject data = new JsonObject();
        for(Map.Entry<String, JsonElement> entry: source.entrySet()) {
            if(entry.getValue().isJsonPrimitive()) data.addProperty(entry.getKey(), entry.getValue().getAsString());
        }
        JsonObject notification = new JsonObject();
        notification.addProperty("title", string(source, "application", "Gator"));
        notification.addProperty("body", ApnsPushSender.notificationBody(source));
        JsonObject message = new JsonObject();
        message.addProperty("token", token);
        message.add("notification", notification);
        message.add("data", data);
        JsonObject root = new JsonObject();
        root.add("message", message);
        return root;
    }

    static int retrySeconds(int attempts) {
        return Math.min(300, 1 << Math.min(Math.max(attempts, 1), 8));
    }

    static Result failure(int status, String body) {
        // A 404 alone can also mean that the configured endpoint is wrong.
        if(status == 404) {
            try {
                var error = JsonParser.parseString(body).getAsJsonObject().getAsJsonObject("error");
                if(error != null && error.has("details")) {
                    for(JsonElement value : error.getAsJsonArray("details")) {
                        if(!value.isJsonObject()) continue;
                        JsonObject detail = value.getAsJsonObject();
                        if("type.googleapis.com/google.firebase.fcm.v1.FcmError".equals(string(detail, "@type", ""))
                                && "UNREGISTERED".equals(string(detail, "errorCode", "")))
                            return new Result(false, true, "FCM HTTP 404 UNREGISTERED", true);
                    }
                }
            } catch(com.google.gson.JsonParseException | IllegalStateException | ClassCastException malformed) {
                // Keep the token if FCM did not supply a usable reason.
            }
        }
        return new Result(false, status == 400 || status == 404, "FCM HTTP " + status);
    }

    private static String string(JsonObject object, String name, String fallback) {
        return object.has(name) && object.get(name).isJsonPrimitive() ? object.get(name).getAsString() : fallback;
    }

    record Result(boolean sent, boolean permanent, String error, boolean invalidToken) {
        Result(boolean sent, boolean permanent, String error) {
            this(sent, permanent, error, false);
        }
    }
}
