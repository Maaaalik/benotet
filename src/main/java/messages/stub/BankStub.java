package messages.stub;

import messages.codec.Messages;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/*
 * Stub für die Bank (Aufgabe 2).
 *
 * Stub = so ne dumme testversion. Der hat keine logik, kein konto, keine pin-prüfung.
 * Der antwortet einfach auf jede anfrage mit ner festen passenden antwort.
 * Damit testen wir NUR ob die nachrichten heile übers netz kommen, nicht ob die bank richtig rechnet.
 *
 *   HELLO          -> OK
 *   AUTH pin       -> OK            (egal welche pin)
 *   BAL? konto     -> OK 1000.00    (immer 1000)
 *   WD? konto x    -> OK DISPENSED x
 *   BYE            -> OK, danach verbindung zu
 *   kaputt         -> ERR Ungueltige Nachricht
 *
 * Starten: java messages.stub.BankStub [port]   (ohne angabe port 5000)
 */
public class BankStub {

    public static void main(String[] args) throws IOException {
        // wenn man nen port mitgibt nehmen wir den, sonst 5000
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 5000;

        // ServerSocket(port) hört auf allen netzwerkkarten, also auch wenn der client auf nem anderen rechner ist.
        // try (...) = try-with-resources: was in der klammer aufgemacht wird, wird am ende automatisch geschlossen,
        // auch wenn ne exception fliegt. spart uns die ganzen close() aufrufe
        try (ServerSocket serverSocket = new ServerSocket(port)) {
            System.out.println("[BankStub] lauscht auf Port " + port + " (Strg+C zum Beenden)");

            // endlosschleife damit man mehrmals hintereinander testen kann ohne den stub neu zu starten
            while (true) {
                // accept() wartet bis ein client sich verbindet
                try (Socket s = serverSocket.accept()) {
                    System.out.println("[BankStub] verbunden mit " + s.getRemoteSocketAddress());
                    handle(s);
                    System.out.println("[BankStub] Verbindung beendet");
                } catch (IOException e) {
                    // wenn bei einem client was schiefgeht soll der stub trotzdem weiterlaufen
                    System.out.println("[BankStub] Verbindungsfehler: " + e.getMessage());
                }
            }
        }
    }

    private static void handle(Socket s) throws IOException {
        // der socket gibt uns nur rohe bytes. InputStreamReader macht daraus zeichen (mit UTF-8),
        // BufferedReader gibt uns dann readLine() damit wir zeile für zeile lesen können
        BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
        BufferedWriter out = new BufferedWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8));

        String line;
        // readLine() gibt null zurück wenn der client die verbindung zumacht -> dann sind wir fertig
        while ((line = in.readLine()) != null) {
            System.out.println("  <- " + line);
            Messages ans;
            boolean ende = false;

            try {
                Messages req = Messages.decode(line.getBytes(StandardCharsets.UTF_8));
                switch (req.getAction()) {
                    case "HELLO", "AUTH" -> ans = Messages.ok();
                    case "BAL?" -> ans = Messages.okAmount(1000.00);
                    case "WD?" -> ans = Messages.okDispensed(req.getAmount());
                    case "BYE" -> { ans = Messages.ok(); ende = true; }
                    // wenn der client z.B. "OK" schickt: ist zwar ne gültige nachricht, aber ne antwort und keine anfrage
                    default -> ans = Messages.error("Keine Anfrage");
                }
            } catch (IllegalArgumentException e) {
                // decode hat die nachricht abgelehnt -> ERR zurück statt abstürzen
                ans = Messages.error("Ungueltige Nachricht");
            }

            String text = new String(ans.encode(), StandardCharsets.UTF_8);
            out.write(text + "\r\n");   // \r\n = CRLF, so weiß der client wo die nachricht zu ende ist
            out.flush();                // BufferedWriter sammelt erst, flush schickt wirklich ab
            System.out.println("  -> " + text);
            if (ende) return;   // erst antworten, DANN aufhören (das war vorher beim BYE der fehler)
        }
    }
}
