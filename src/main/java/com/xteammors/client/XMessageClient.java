package com.xteammors.client;

import com.alibaba.fastjson.JSON;
import okhttp3.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class XMessageClient extends WebSocketListener {

    private static final Logger logger = LoggerFactory.getLogger(XMessageClient.class);
    private static final long RECONNECT_INTERVAL = 3000; // 3 seconds
    private static final long PING_INTERVAL = 5; // 5 seconds

    private final String serverUrl;
    private final String fromUid;
    private final String token;
    private final String deviceId;
    private final String encryptionKey;

    private OkHttpClient client;
    private WebSocket webSocket;
    // private Gson gson; // Removed Gson
    private ScheduledExecutorService executorService;
    private ScheduledFuture<?> pingTask;

    private final AtomicBoolean isConnected = new AtomicBoolean(false);
    private final AtomicBoolean isLoggedIn = new AtomicBoolean(false);
    private boolean isReconnecting = false;
    
    // Store last created group ID for testing
    private String lastCreatedGroupId = "GROUP_TEST_001"; 

    public XMessageClient(String serverUrl, String fromUid, String token) {
        this.serverUrl = serverUrl;
        this.fromUid = fromUid;
        this.token = token;
        this.deviceId = String.valueOf(System.currentTimeMillis());
        this.encryptionKey = SecurityUtil.getUidKey(fromUid);
        
        this.client = new OkHttpClient.Builder()
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .build();
        // this.gson = new Gson(); // Removed Gson
        this.executorService = Executors.newSingleThreadScheduledExecutor();
    }

    public void connect() {
        if (isConnected.get()) return;

        Request request = new Request.Builder()
                .url(serverUrl)
                .build();

        logger.info("Connecting to {}", serverUrl);
        // Use 'this' as the listener since we extend WebSocketListener
        webSocket = client.newWebSocket(request, this);
    }

    @Override
    public void onOpen(WebSocket webSocket, Response response) {
        logger.info("Connected to server");
        isConnected.set(true);
        isReconnecting = false;
        // Auto-login on connect
        login();
    }

    @Override
    public void onMessage(WebSocket webSocket, String text) {
        logger.info("Received raw: {}", text);
        try {
            String jsonStr;
            if (XJSONUtils.isJsonFast(text)) {
                jsonStr = text;
            } else {
                logger.info("Message is encrypted, decrypting...");
                try {
                    jsonStr = SecurityUtil.decrypt(encryptionKey, text);
                    logger.info("Decrypted: {}", jsonStr);
                } catch (Exception e) {
                    logger.error("Decryption failed", e);
                    return;
                }
            }
            
            Message message = JSON.parseObject(jsonStr, Message.class); // Use FastJson
            handleEvent(message);
        } catch (Exception e) {
            logger.error("Failed to process message", e);
        }
    }

    @Override
    public void onClosing(WebSocket webSocket, int code, String reason) {
        logger.info("Closing: {} / {}", code, reason);
        webSocket.close(1000, null);
        handleDisconnect();
    }

    @Override
    public void onClosed(WebSocket webSocket, int code, String reason) {
        logger.info("Closed: {} / {}", code, reason);
        handleDisconnect();
    }

    @Override
    public void onFailure(WebSocket webSocket, Throwable t, Response response) {
        logger.error("Connection failed: {}", t.getMessage());
        handleDisconnect();
    }

    private void handleDisconnect() {
        isConnected.set(false);
        isLoggedIn.set(false);
        stopPing();
        if (!isReconnecting) {
            isReconnecting = true;
            scheduleReconnect();
        }
    }

    private void scheduleReconnect() {
        logger.info("Scheduling reconnect in {} ms", RECONNECT_INTERVAL);
        try {
            Thread.sleep(RECONNECT_INTERVAL);
            connect();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void sendMessage(Message message) {
        if (webSocket != null && isConnected.get()) {
            message.setcTimest(String.valueOf(System.currentTimeMillis()));
            String jsonStr = JSON.toJSONString(message); // Use FastJson
            
            String payload;
            // Login message (1000000) is NOT encrypted
            if ("1000000".equals(message.getEventId())) {
                payload = jsonStr;
                logger.info("Sending (Plain): {}", payload);
            } else {
                // Other messages ARE encrypted
                payload = SecurityUtil.encrypt(encryptionKey, jsonStr);
                logger.info("Sending (Encrypted): {} (Original: {})", payload, jsonStr);
            }
            
            webSocket.send(payload);
        } else {
            logger.warn("Cannot send message, not connected");
        }
    }

    private void login() {
        Message msg = new Message();
        msg.setEventId("1000000");
        msg.setFromUid(fromUid);
        msg.setToken(token); // Token is required for login
        msg.setDeviceId(deviceId);
        msg.setDataBody("{}");
        sendMessage(msg);
    }

    private void startPing() {
        if (pingTask != null && !pingTask.isCancelled()) return;
        
        logger.info("Starting ping task (every {} seconds)", PING_INTERVAL);
        pingTask = executorService.scheduleAtFixedRate(() -> {
            if (isConnected.get() && isLoggedIn.get()) {
                sendPing();
            }
        }, 0, PING_INTERVAL, TimeUnit.SECONDS);
    }

    private void stopPing() {
        if (pingTask != null) {
            logger.info("Stopping ping task");
            pingTask.cancel(true);
            pingTask = null;
        }
    }

    private void sendPing() {
        Message msg = new Message();
        msg.setEventId("9000000");
        msg.setFromUid(fromUid);
        msg.setToken(""); // Token is empty for non-login messages
        msg.setDeviceId(deviceId);
        sendMessage(msg);
    }
    
    // --- New Functionality Methods ---

    public void sendPrivateMessage(String toUid, String content) {
        Message msg = new Message();
        msg.setEventId("1000001");
        msg.setFromUid(fromUid);
        msg.setToUid(toUid);
        msg.setToken(""); // Token is empty for non-login messages
        msg.setDeviceId(deviceId);
        msg.setIsGroup("0");
        msg.setDataBody("{\"content\":\"" + content + "\"}");
        sendMessage(msg);
    }

    private void sendAck(String toUid, String messageId) {
        Message msg = new Message();
        msg.setEventId("1000002");
        msg.setFromUid(fromUid);
        msg.setToUid(toUid); // Send ACK back to sender (or server depending on protocol)
        msg.setToken(""); // Token is empty for non-login messages
        msg.setDeviceId(deviceId);
        
        // Format: ["sTimest"]
        List<String> ids = Collections.singletonList(messageId);
        msg.setDataBody(JSON.toJSONString(ids));
        
        sendMessage(msg);
    }

    public void createGroup() {
        Message msg = new Message();
        msg.setEventId("5000001");
        msg.setFromUid(fromUid);
        msg.setToken(""); // Token is empty for non-login messages
        msg.setDeviceId(deviceId);
        msg.setIsGroup("1");
        // User provided JSON structure
        String dataBody = "[\n" +
                "    {\n" +
                "        \"userId\": \"3000_2101\",\n" +
                "        \"isAdmin\": \"1\"\n" +
                "    },\n" +
                "    {\n" +
                "        \"userId\": \"3000_2102\",\n" +
                "        \"isAdmin\": \"0\"\n" +
                "    },\n" +
                "    {\n" +
                "        \"userId\": \"3000_2103\",\n" +
                "        \"isAdmin\": \"0\"\n" +
                "    }\n" +
                "]";
        msg.setDataBody(dataBody);
        sendMessage(msg);
    }

    public void joinGroup(String groupId) {
        Message msg = new Message();
        msg.setEventId("5000002");
        msg.setFromUid(fromUid);
        msg.setToken(""); // Token is empty for non-login messages
        msg.setDeviceId(deviceId);
        msg.setIsGroup("1");
        msg.setGroupId(groupId);
        String dataBody = "[\n" +
                "    {\n" +
                "        \"userId\": \"3000_2104\",\n" +
                "        \"isAdmin\": \"0\"\n" +
                "    }\n" +
                "]";
        msg.setDataBody(dataBody);
        sendMessage(msg);
    }

    public void leaveGroup(String groupId) {
        Message msg = new Message();
        msg.setEventId("5000005");
        msg.setFromUid(fromUid);
        msg.setToken(""); // Token is empty for non-login messages
        msg.setDeviceId(deviceId);
        msg.setIsGroup("1");
        msg.setGroupId(groupId);
        String dataBody = "[\n" +
                "    {\n" +
                "        \"userId\": \"3000_2102\",\n" +
                "        \"isAdmin\": \"0\"\n" +
                "    }\n" +
                "]";
        msg.setDataBody(dataBody);
        sendMessage(msg);
    }

    public void sendGroupMessage(String groupId, String content) {
        Message msg = new Message();
        msg.setEventId("5000004");
        msg.setFromUid(fromUid);
        msg.setToken(""); // Token is empty for non-login messages
        msg.setDeviceId(deviceId);
        msg.setIsGroup("1");
        msg.setGroupId(groupId);
        msg.setDataBody("{\"content\":\"" + content + "\"}");
        sendMessage(msg);
    }

    public void dismissGroup(String groupId) {
        Message msg = new Message();
        msg.setEventId("5000003");
        msg.setFromUid(fromUid);
        msg.setToken(""); // Token is empty for non-login messages
        msg.setDeviceId(deviceId);
        msg.setIsGroup("1");
        msg.setGroupId(groupId);
        msg.setDataBody("{}");
        sendMessage(msg);
    }
    
    // Setter to allow manual group ID update from Main
    public void setLastCreatedGroupId(String groupId) {
        this.lastCreatedGroupId = groupId;
    }
    
    public String getLastCreatedGroupId() {
        return this.lastCreatedGroupId;
    }

    private void handleEvent(Message message) {
        String eventId = message.getEventId();
        if (eventId == null) return;

        switch (eventId) {
            case "1000000": // Login Response
                if ("Success".equals(message.getDataBody())) {
                    logger.info("Login Successful!");
                    isLoggedIn.set(true);
                    startPing();
                } else {
                    logger.warn("Login Failed: {}", message.getDataBody());
                    isLoggedIn.set(false);
                    stopPing();
                }
                break;
            case "1000001": // Receive Private Message
                logger.info("Received Private Message from {}: {}", message.getFromUid(), message.getDataBody());
                // Automatically reply with ACK 1000002
                String msgId = message.getsTimest();
                if (msgId != null && !msgId.isEmpty()) {
                     logger.info("Sending ACK 1000002 for Private Message ID: {}", msgId);
                     sendAck(message.getFromUid(), msgId);
                } else {
                     logger.warn("Received Private Message without sTimest, cannot send ACK");
                }
                break;
            case "1000002": // ACK
                logger.info("Received ACK");
                break;
            case "5000001": // Create Group Response
                logger.info("Create Group Event Response: {}", message.getDataBody());
                // In a real app, we would parse the group ID from the response here
                break;
            case "5000002": // Join Group
                logger.info("Join Group Event Response");
                break;
            case "5000003": // Dismiss Group
                logger.info("Dismiss Group Event Response");
                break;
            case "5000004": // Send Group Message
                logger.info("Received Group Message from {} in group {}: {}", message.getFromUid(), message.getGroupId(), message.getDataBody());
                break;
            case "5000005": // Leave Group
                logger.info("Leave Group Event Response");
                break;
            case "9000000": // Ping Response
                logger.info("Received Ping Response");
                break;
            default:
                logger.info("Unknown Event: {}", eventId);
        }
    }
}
