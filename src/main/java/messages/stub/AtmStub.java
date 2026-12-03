package messages.stub;

import messages.codec.Messages;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;

/*
 * Stub für den Geldautomaten (Aufgabe 2).
 *
 * Damit kann man von hand nachrichten an die bank schicken und schauen was zurückkommt.
 * "auf kontrollierte weise" aus der aufgabe heißt genau das: wir bestimmen was wann rausgeht.
 *
 * Befehle in der konsole:
 *   all             schickt einmal alles durch (+ eine kaputte nachricht damit auch ERR vorkommt)
 *                   -> ideal für den wireshark-trace, da ist dann jeder nachrichtentyp drin
 *   HELLO / AUTH 1234 / BAL? DE12345 / WD? DE12345 50.00 / BYE
 *                   wird erst durch den codec geprüft und nur gesendet wenns gültig ist
 *   raw <text>      schickt den text ungeprüft, zum testen was die bank bei müll macht
 *   quit            verbindung zu
 *
 * Starten: java messages.stub.AtmStub [host] [port]   (ohne angabe localhost 5000)
 * Mit zwei rechnern: als host die IP vom bank-rechner nehmen (ipconfig bzw. ip addr)
 */
public class AtmStub {

    private final BufferedReader in;
    private final BufferedWriter out;

    private AtmStub(Socket s) throws IOException {
        // gleiche stream-kette wie beim server: bytes -> zeichen (UTF-8) -> gepuffert
        in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
        out = new BufferedWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8));
    }

    public static void main(String[] args) throws IOException {
        String host = args.length > 0 ? args[0] : "localhost";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 5000;

        // new Socket(...) baut die TCP-verbindung auf (da passiert der 3-way-handshake den man in wireshark sieht)
        try (Socket s = new Socket(host, port); Scanner console = new Scanner(System.in)) {
            // wenn 5 sekunden keine antwort kommt gibts ne SocketTimeoutException statt ewig zu hängen
            s.setSoTimeout(5_000);
            System.out.println("[AtmStub] verbunden mit " + s.getRemoteSocketAddress());
            System.out.println("Befehle: all | HELLO | AUTH <pin> | BAL? <konto> | WD? <konto> <betrag> | BYE | raw <text> | quit");
            AtmStub stub = new AtmStub(s);

            while (console.hasNextLine()) {
                String cmd = console.nextLine().trim();
                if (cmd.isEmpty()) continue;
                if (cmd.equals("quit")) break;

                if (cmd.equals("all")) {
                    stub.sendAll();
                } else if (cmd.startsWith("raw ")) {
                    stub.exchange(cmd.substring(4));   // alles nach "raw " einfach so raushauen
                } else {
                    try {
                        // trick: wir decoden die eingabe erst. wenn das klappt ist sie gültig und wir encoden sie wieder.
                        // so geht nur raus was zur ABNF passt
                        Messages m = Messages.decode(cmd.getBytes(StandardCharsets.UTF_8));
                        stub.exchange(new String(m.encode(), StandardCharsets.UTF_8));
                    } catch (IllegalArgumentException e) {
                        System.out.println("  ungueltig: " + e.getMessage() + "  (mit 'raw' trotzdem senden)");
                        continue;
                    }
                }
                // nach BYE macht der server zu, also hören wir hier auch auf
                if (cmd.equals("BYE") || cmd.equals("all")) break;
            }
        }
        System.out.println("[AtmStub] Verbindung geschlossen");
    }

    // einmal jeder anfrage-typ. die bank antwortet dann auch mit jedem antwort-typ einmal
    private void sendAll() throws IOException {
        exchange(Messages.hello());                   // -> OK
        exchange(Messages.auth("1234"));              // -> OK
        exchange(Messages.balance("DE12345"));        // -> OK 1000.00
        exchange(Messages.withdraw("DE12345", 50.00)); // -> OK DISPENSED 50.00
        exchange("FOO");                              // -> ERR (absichtlich kaputt)
        exchange(Messages.bye());                     // -> OK
    }

    // zwei versionen von exchange: eine nimmt ne Messages, die andere nen fertigen String.
    // die erste macht nur encode und ruft dann die zweite auf
    private void exchange(Messages m) throws IOException {
        exchange(new String(m.encode(), StandardCharsets.UTF_8));
    }

    // schickt eine zeile und wartet auf genau eine antwortzeile
    private void exchange(String line) throws IOException {
        out.write(line + "\r\n");
        out.flush();   // ohne flush bleibt das im puffer und der server wartet für immer
        System.out.println("  -> " + line);

        try {
            String reply = in.readLine();
            if (reply == null) {
                System.out.println("  <- (Verbindung vom Server geschlossen)");
                return;
            }
            try {
                // antwort auch durch den codec, damit wir sehen ob die bank sich an die ABNF hält
                Messages ans = Messages.decode(reply.getBytes(StandardCharsets.UTF_8));
                System.out.println("  <- " + reply + "   [" + ans.getAction() + "]");
            } catch (IllegalArgumentException e) {
                System.out.println("  <- " + reply + "   [UNGUELTIGE ANTWORT]");
            }
        } catch (SocketTimeoutException e) {
            System.out.println("  <- (keine Antwort innerhalb von 5 s)");
        }
    }
}
