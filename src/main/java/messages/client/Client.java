package messages.client;

import messages.codec.Messages;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Scanner;

/*
 * Der richtige Geldautomat (Aufgabe 4).
 *
 * Ablauf wie an nem echten automaten:
 *   1. HELLO an die bank
 *   2. pin eintippen -> AUTH (bei falscher pin nochmal, nach 3x sperrt die bank)
 *   3. menü: 1 kontostand (BAL?), 2 abheben (WD?), 3 karte raus (BYE)
 *
 * Der automat kennt nur "seine" karte, also eine kontonummer.
 *
 * Starten: java messages.client.Client [host] [port] [konto]
 *          ohne angaben: localhost 5000 DE12345
 */
public class Client {

    private BufferedReader in;
    private BufferedWriter out;
    private final Scanner console = new Scanner(System.in);   // für die tastatureingabe

    public void run(String host, int port, String konto) throws IOException {
        // try-with-resources: socket wird am ende automatisch zugemacht, und damit auch in/out
        try (Socket socket = new Socket(host, port)) {
            socket.setSoTimeout(5_000);   // max 5 sek auf ne antwort warten, sonst exception statt ewig hängen
            in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

            System.out.println("=== Geldautomat === (Karte: " + konto + ")");

            // 1) hallo sagen
            Messages ans = request(Messages.hello());
            if (!ans.getAction().equals("OK")) {
                System.out.println("Bank nicht bereit: " + ans.getErr());
                return;
            }

            // 2) anmelden. wenns nicht klappt (gesperrt) sind wir hier fertig
            if (!anmelden()) return;

            // 3) menü, läuft bis man 3 drückt
            boolean laeuft = true;
            while (laeuft) {
                System.out.println();
                System.out.println("1) Kontostand   2) Abheben   3) Karte ausgeben");
                System.out.print("Auswahl: ");
                String wahl = console.nextLine().trim();

                switch (wahl) {
                    case "1" -> {
                        ans = request(Messages.balance(konto));
                        // gucken was für ne antwort kam
                        switch (ans.getAction()) {
                            // Locale.GERMANY nur für die anzeige, damit da 1000,00 statt 1000.00 steht
                            case "OK_AMT" -> System.out.printf(Locale.GERMANY, "Kontostand: %.2f EUR%n", ans.getAmount());
                            case "ERR" -> System.out.println("Fehler: " + ans.getErr());
                            default -> System.out.println("Unerwartete Antwort: " + ans);
                        }
                    }
                    case "2" -> {
                        Double betrag = betragEinlesen();
                        if (betrag == null) continue;   // falsche eingabe -> zurück ins menü, nix senden
                        ans = request(Messages.withdraw(konto, betrag));
                        switch (ans.getAction()) {
                            case "OK_WD" -> System.out.printf(Locale.GERMANY, "Bitte entnehmen Sie %.2f EUR%n", ans.getAmount());
                            case "ERR" -> System.out.println("Abheben nicht moeglich: " + ans.getErr());
                            default -> System.out.println("Unerwartete Antwort: " + ans);
                        }
                    }
                    case "3" -> laeuft = false;
                    default -> System.out.println("Bitte 1, 2 oder 3 eingeben.");
                }
            }

            // 4) tschüss sagen, bank antwortet mit OK und macht die verbindung zu
            request(Messages.bye());
            System.out.println("Auf Wiedersehen!");
        }
    }

    // fragt so lange nach der pin bis die bank OK sagt oder die karte gesperrt ist.
    // gibt true zurück wenn angemeldet, false wenn gesperrt
    private boolean anmelden() throws IOException {
        while (true) {
            System.out.print("PIN eingeben: ");
            String pin = console.nextLine().trim();
            // vertipper schon hier abfangen, sonst würde encode() ne exception werfen
            if (!pin.matches("[0-9]{4,6}")) {
                System.out.println("Die PIN besteht aus 4 bis 6 Ziffern.");
                continue;
            }

            Messages ans = request(Messages.auth(pin));
            switch (ans.getAction()) {
                case "OK" -> { return true; }
                case "ERR" -> {
                    System.out.println("Fehler: " + ans.getErr());
                    if (ans.getErr().equals("PIN gesperrt")) {
                        System.out.println("Karte wird eingezogen.");
                        return false;   // die bank hat die verbindung eh schon zugemacht
                    }
                    // sonst einfach nochmal (schleife geht weiter)
                }
                default -> {
                    System.out.println("Unerwartete Antwort: " + ans);
                    return false;
                }
            }
        }
    }

    // betrag von der tastatur lesen. gibt null zurück wenn quatsch eingegeben wurde
    private Double betragEinlesen() {
        System.out.print("Betrag (z.B. 50 oder 50.00): ");
        // komma zu punkt, damit man auch "50,50" tippen kann wie man das so gewohnt ist
        String s = console.nextLine().trim().replace(',', '.');
        try {
            double b = Double.parseDouble(s);
            if (b <= 0) throw new NumberFormatException();   // 0 oder negativ zählt auch als quatsch
            return b;
        } catch (NumberFormatException e) {
            System.out.println("Ungueltiger Betrag.");
            return null;
        }
    }

    // schickt eine nachricht und wartet auf GENAU eine antwort (request/response)
    private Messages request(Messages msg) throws IOException {
        out.write(new String(msg.encode(), StandardCharsets.UTF_8));
        out.write("\r\n");   // CRLF = nachrichtenende
        out.flush();         // ohne flush gehts nicht raus

        String line = in.readLine();
        // null heißt die bank hat aufgelegt. lieber ne klare fehlermeldung als NullPointerException
        if (line == null) {
            throw new EOFException("Bank hat die Verbindung geschlossen");
        }
        return Messages.decode(line.getBytes(StandardCharsets.UTF_8));
    }

    public static void main(String[] args) throws IOException {
        String host = args.length > 0 ? args[0] : "localhost";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 5000;
        String konto = args.length > 2 ? args[2] : "DE12345";
        new Client().run(host, port, konto);
    }
}
