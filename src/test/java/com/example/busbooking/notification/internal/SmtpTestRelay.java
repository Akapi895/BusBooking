package com.example.busbooking.notification.internal;

import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Single loopback SMTP exchange with a deterministic pause before the DATA response. */
final class SmtpTestRelay {
    static boolean receivedContent(String finalReply, Runnable beforeData, Consumer<JavaMailSenderImpl> deliver)
            throws Exception {
        try (var server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
             var executor = Executors.newSingleThreadExecutor()) {
            server.setSoTimeout(5000);
            var received = executor.submit(() -> receive(server, finalReply, beforeData));
            var smtp = new JavaMailSenderImpl();
            smtp.setHost(server.getInetAddress().getHostAddress());
            smtp.setPort(server.getLocalPort());
            smtp.getJavaMailProperties().put("mail.smtp.timeout", "5000");
            deliver.accept(smtp);
            return received.get(6, TimeUnit.SECONDS);
        }
    }

    private static boolean receive(ServerSocket server, String finalReply, Runnable beforeData) throws Exception {
        try (var socket = server.accept()) {
            socket.setSoTimeout(5000);
            var input = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            var output = new PrintWriter(socket.getOutputStream(), true);
            output.println("220 localhost");
            boolean body = false;
            for (String line; (line = input.readLine()) != null; ) {
                if (line.equals("DATA")) {
                    beforeData.run();
                    output.println("354 send data");
                    while ((line = input.readLine()) != null && !line.equals(".")) {
                        if (!line.isEmpty() && !line.equals("QUIT")) body = true;
                    }
                    if (finalReply == null) return body;
                    output.println(finalReply);
                } else if (line.equals("QUIT")) {
                    output.println("221 bye");
                    break;
                } else {
                    output.println("250 OK");
                }
            }
            return body;
        }
    }
}
