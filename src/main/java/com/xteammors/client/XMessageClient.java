package com.xteammors.client;

import com.alibaba.fastjson.JSON;
import com.xteammors.client.observer.XMessageManagerSubject;
import com.xteammors.client.observer.XMessageObserver;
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
    
    // Use XMessageManagerSubject to manage multiple observers
    private final XMessageManagerSubject messageSubject = new XMessageManagerSubject();

    private OkHttpClient client;
    private WebSocket webSocket;
    private ScheduledExecutorService executorService;
    private ScheduledFuture<?> pingTask;

    private final AtomicBoolean isConnected = new AtomicBoolean(false);
    private final AtomicBoolean isLoggedIn = new AtomicBoolean(false);
    private boolean isReconnecting = false;


    public XMessageClient(String serverUrl, String fromUid, String token, String deviceId) {
        this.serverUrl = serverUrl;
        this.fromUid = fromUid;
        this.token = token;
        this.deviceId = deviceId;
        this.encryptionKey = SecurityUtil.getUidKey(fromUid);
        
        this.client = new OkHttpClient.Builder()
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .build();
        this.executorService = Executors.newSingleThreadScheduledExecutor();
    }
    
    public void addObserver(XMessageObserver observer) {
        messageSubject.addObserver(observer);
    }
    
    public void removeObserver(XMessageObserver observer) {
        messageSubject.deleteObserver(observer);
    }

    public void connect() {
        if (isConnected.get()) return;

        Request request = new Request.Builder()
                .url(serverUrl)
                .build();
        messageSubject.publish("Connecting to "+serverUrl);
        webSocket = client.newWebSocket(request, this);
    }

    @Override
    public void onOpen(WebSocket webSocket, Response response) {
        messageSubject.publish("Connected to server");
        isConnected.set(true);
        isReconnecting = false;
        // Auto-login on connect
        login();
    }

    @Override
    public void onMessage(WebSocket webSocket, String text) {
        try {
            String jsonStr;
            if (XJSONUtils.isJsonFast(text)) {
                jsonStr = text;
            } else {
                try {
                    jsonStr = SecurityUtil.decrypt(encryptionKey, text);
                } catch (Exception e) {
                    messageSubject.publishError("Decryption failed: " + e.getMessage());
                    return;
                }
            }
            
            // Notify observers about the incoming message
            messageSubject.publish(jsonStr);

            Message message = JSON.parseObject(jsonStr, Message.class); // Use FastJson
            handleEvent(message);
        } catch (Exception e) {
            messageSubject.publishError("Failed to process message: " + e.getMessage());
        }
    }

    @Override
    public void onClosing(WebSocket webSocket, int code, String reason) {
        messageSubject.publish("Closing:" +code + "/" + reason);
        webSocket.close(1000, null);
        handleDisconnect();
    }

    @Override
    public void onClosed(WebSocket webSocket, int code, String reason) {
        messageSubject.publish("Closed:" +code + "/" + reason);
        handleDisconnect();
    }

    @Override
    public void onFailure(WebSocket webSocket, Throwable t, Response response) {
        messageSubject.publishError("Connection failed: " + t.getMessage());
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
            System.out.println("sendMessage="+jsonStr);

            String payload;
            // Login message (1000000) is NOT encrypted
            if ("1000000".equals(message.getEventId())) {
                payload = jsonStr;
            } else {
                // Other messages ARE encrypted
                payload = SecurityUtil.encrypt(encryptionKey, jsonStr);
            }
            webSocket.send(payload);
        } else {
            messageSubject.publishError("Cannot send message, not connected");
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

        pingTask = executorService.scheduleAtFixedRate(() -> {
            if (isConnected.get() && isLoggedIn.get()) {
                sendPing();
            }
        }, 0, PING_INTERVAL, TimeUnit.SECONDS);
    }

    private void stopPing() {
        if (pingTask != null) {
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

    public void sendPrivateMessage(String toUid, String content,String isCache) {
        Message msg = new Message();
        msg.setEventId("1000001");
        msg.setFromUid(fromUid);
        msg.setToUid(toUid);
        msg.setToken(""); // Token is empty for non-login messages
        msg.setDeviceId(deviceId);
        msg.setIsGroup("0");
        msg.setIsCache(isCache);
        msg.setDataBody(content);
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


    public void sendGroupMessage(String groupId, String content,String isCache) {
        Message msg = new Message();
        msg.setEventId("5000004");
        msg.setFromUid(fromUid);
        msg.setToken(""); // Token is empty for non-login messages
        msg.setDeviceId(deviceId);
        msg.setIsGroup("1");
        msg.setGroupId(groupId);
        msg.setIsCache(isCache);
        msg.setDataBody(content);
        sendMessage(msg);
    }

    private void handleEvent(Message message) {
        String eventId = message.getEventId();
        if (eventId == null) return;

        switch (eventId) {
            case "1000000": // Login Response
                if ("Success".equals(message.getDataBody())) {
                    messageSubject.publish("Login Successful!");
                    isLoggedIn.set(true);
                    startPing();
                } else {
                    messageSubject.publish("Login Failed: "+message.getDataBody());
                    isLoggedIn.set(false);
                    stopPing();
                }
                break;
            case "1000001": // Receive Private Message
                // Automatically reply with ACK 1000002
                String msgId = message.getsTimest();
                if (msgId != null && !msgId.isEmpty()) {
                     sendAck(message.getFromUid(), msgId);
                } else {
                    messageSubject.publishError("Received Private Message without sTimest, cannot send ACK");
                }
                break;

        }
    }
}
