package gator.websockets.realtime;

import com.google.gson.JsonObject;

public final class FcmPushSenderSelfCheck {
    private FcmPushSenderSelfCheck() {}

    public static void run() {
        JsonObject request = FcmPushSender.request("token", "{\"type\":\"login.authorization\",\"application\":\"Gator Mail\"}");
        assert "token".equals(request.getAsJsonObject("message").get("token").getAsString());
        assert "login.authorization".equals(request.getAsJsonObject("message").getAsJsonObject("data").get("type").getAsString());
        String unregistered = """
                {"error":{"details":[{"@type":"type.googleapis.com/google.firebase.fcm.v1.FcmError","errorCode":"UNREGISTERED"}]}}
                """;
        assert FcmPushSender.failure(404, unregistered).invalidToken();
        assert !FcmPushSender.failure(404, "UNREGISTERED").invalidToken();
        assert !FcmPushSender.failure(404, "{}").invalidToken();
        assert !FcmPushSender.failure(404, unregistered.replace("FcmError","ErrorInfo")).invalidToken();
        assert !FcmPushSender.failure(503, unregistered).invalidToken();
        assert !FcmPushSender.failure(400, unregistered.replace("UNREGISTERED","INVALID_ARGUMENT")).invalidToken();
        assert FcmPushSender.retrySeconds(1) == 2;
        assert FcmPushSender.retrySeconds(20) == 256;
        assert FcmPushSender.failure(400, "INVALID_ARGUMENT").permanent();
        assert !FcmPushSender.failure(503, "UNAVAILABLE").permanent();
    }
}
