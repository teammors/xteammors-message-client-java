package com.xteammors.client;

import java.util.Scanner;

public class Main {
    public static void main(String[] args) {

        String fromUid = "3000_2101";
        String token = "DUHFc36HzbZwaRtOB8RDfSUnnYbCLRfI";
        String serverIp = "ws://127.0.0.1:9922";

        System.out.println("Starting XMessageClient...");
        System.out.println("Target Server: " + serverIp);
        System.out.println("User: " + fromUid);

        XMessageClient client = new XMessageClient(serverIp, fromUid, token);
        client.connect();

        System.out.println("Available commands:");
        System.out.println("  pm: Send private message to 3000_2102");
        System.out.println("  cg: Create Group (3000_2101, 3000_2102, 3000_2103)");
        System.out.println("  jg: Join Group (3000_2104) [Uses last created group ID]");
        System.out.println("  lg: Leave Group (3000_2102) [Uses last created group ID]");
        System.out.println("  gm: Send Group Message [Uses last created group ID]");
        System.out.println("  dg: Dismiss Group [Uses last created group ID]");
        System.out.println("  setgid <id>: Manually set group ID for testing");
        System.out.println("  exit: Exit");

        Scanner scanner = new Scanner(System.in);
        while (true) {
            String input = scanner.nextLine().trim();
            if ("exit".equalsIgnoreCase(input)) {
                break;
            } else if ("pm".equalsIgnoreCase(input)) {
                client.sendPrivateMessage("3000_2102", "Hello 3000_2102, this is a private message from " + fromUid);
            } else if ("cg".equalsIgnoreCase(input)) {
                // Modified to call createGroup without arguments as defined in XMessageClient
                client.createGroup();
            } else if ("jg".equalsIgnoreCase(input)) {
                client.joinGroup(client.getLastCreatedGroupId());
            } else if ("lg".equalsIgnoreCase(input)) {
                client.leaveGroup(client.getLastCreatedGroupId());
            } else if ("gm".equalsIgnoreCase(input)) {
                client.sendGroupMessage(client.getLastCreatedGroupId(), "Hello Group, this is a message from " + fromUid);
            } else if ("dg".equalsIgnoreCase(input)) {
                client.dismissGroup(client.getLastCreatedGroupId());
            } else if (input.startsWith("setgid ")) {
                String newGroupId = input.substring(7).trim();
                client.setLastCreatedGroupId(newGroupId);
                System.out.println("Group ID set to: " + newGroupId);
            }
        }
        System.exit(0);
    }
}
