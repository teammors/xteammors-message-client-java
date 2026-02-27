package com.xteammors.client;

import com.xteammors.client.observer.XMessageObserver;

import java.util.Scanner;

public class Main implements XMessageObserver {
    
    public static void main(String[] args) {
        new Main().run();
    }
    
    public void run() {

        String fromUid = "3000_1000";
        String token = "ko4tTyY6wHndu19Eky1iJKoWeLs7D96f";
        String serverIp = "ws://socket.teammors.top";
        String deviceId = "170234781734287341973";

        String exampleGroupId = "test_group_id";

        System.out.println("Starting XMessageClient...");
        System.out.println("Target Server: " + serverIp);
        System.out.println("User: " + fromUid);

        // Instantiate client without observer
        XMessageClient client = new XMessageClient(serverIp, fromUid, token, deviceId);
        // Add observer explicitly
        client.addObserver(this);
        
        client.connect();

        System.out.println("Available commands:");
        System.out.println("  pm: Send private message to 3000_2137");
        System.out.println("  gm: Send Group Message [Uses last created group ID]");
        System.out.println("  exit: Exit");

        Scanner scanner = new Scanner(System.in);
        while (true) {
            String input = scanner.nextLine().trim();
            if ("exit".equalsIgnoreCase(input)) {
                break;
            } else if ("pm".equalsIgnoreCase(input)) {
                client.sendPrivateMessage("3000_2137", "Hello 3000_2137, this is a private message from " + fromUid,"1");
            } else if ("gm".equalsIgnoreCase(input)) {
                client.sendGroupMessage(exampleGroupId, "Hello Group, this is a message from " + fromUid,"1");
            }
        }
        System.exit(0);
    }

    @Override
    public void onIMMessage(String message) {
        System.out.println("[Observer] Received Message: " + message);
    }

    @Override
    public void onIMError(String message) {
        System.err.println("[Observer] Error: " + message);
    }
}
