package messages.server;

import messages.codec.Messages;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/*
 * Die richtige Bank (Aufgabe 4), also mit protokoll- und anwendungslogik.
 *
 * Protokolllogik = "in welcher reihenfolge dürfen nachrichten kommen"
 * Anwendungslogik = "was macht die bank dann eigentlich" (kontostand, abheben, ...)
 *
 * Für die reihenfolge merken wir uns pro verbindung in welchem zustand wir sind:
 *
 *   VERBUNDEN --HELLO--> BEGRUESST --AUTH richtig--> ANGEMELDET --BYE--> fertig
 *                                  --AUTH 3x falsch--> fertig
 *
 * Je nach zustand ist nur bestimmtes erlaubt, z.B. ohne anmelden kein kontostand.
 * Alles was gerade nicht erlaubt ist kriegt ein ERR. BYE geht immer.
 * (das ist das gleiche wie in den sequenzdiagrammen vom ersten blatt, nur in code)
 *
 * Starten: java messages.server.Server [port]   (ohne angabe port 5000)
 */
public class Server {

    // enum = feste liste von werten. besser als booleans wie "begruesst" und "angemeldet",
    // weil man damit nicht aus versehen in nem komischen zustand landet (z.B. angemeldet aber nicht begrüßt)
    enum Zustand { VERBUNDEN, BEGRUESST, ANGEMELDET, BEENDET }

    private static final String RICHTIGE_PIN = "1234";
    private static final int MAX_PIN_VERSUCHE = 3;

    // unsere mini "datenbank": kontonummer -> kontostand
    // (in aufgabe 5 könnte man hier ne echte SQL-datenbank draus machen)
    private final Map<String, Double> konten = new HashMap<>();

    public Server() {
        konten.put("DE12345", 1000.00);
        konten.put("DE67890", 250.00);
    }

    public void start(int port) throws IOException {
        // try-with-resources: alles in der klammer wird am ende automatisch geschlossen
        try (ServerSocket serverSocket = new ServerSocket(port)) {
            System.out.println("Bank wartet auf Verbindungen auf Port " + port + " (Strg+C zum Beenden)");

            // endlosschleife: wenn ein automat fertig ist, wartet die bank auf den nächsten.
            // die konten bleiben dabei erhalten, abgehobenes geld ist also wirklich weg
            while (true) {
                try (Socket clientSocket = serverSocket.accept();
                     // bytes -> zeichen (UTF-8) -> gepuffert mit readLine()
                     BufferedReader in = new BufferedReader(new InputStreamReader(
                             clientSocket.getInputStream(), StandardCharsets.UTF_8));
                     BufferedWriter out = new BufferedWriter(new OutputStreamWriter(
                             clientSocket.getOutputStream(), StandardCharsets.UTF_8))) {

                    System.out.println("Geldautomat verbunden: " + clientSocket.getRemoteSocketAddress());
                    handle(in, out);
                    System.out.println("Verbindung beendet");
                } catch (IOException e) {
                    // fehler bei einem client soll nicht die ganze bank killen
                    System.out.println("Verbindungsfehler: " + e.getMessage());
                }
            }
        }
    }

    // kümmert sich um EINEN verbundenen automaten
    private void handle(BufferedReader in, BufferedWriter out) throws IOException {
        Zustand zustand = Zustand.VERBUNDEN;   // jede neue verbindung fängt hier an
        int fehlversuche = 0;
        String line;

        // läuft bis BEENDET oder bis der client die verbindung zumacht (dann gibt readLine null)
        while (zustand != Zustand.BEENDET && (line = in.readLine()) != null) {
            System.out.println("<- " + line);

            Messages msg;
            try {
                msg = Messages.decode(line.getBytes(StandardCharsets.UTF_8));
            } catch (IllegalArgumentException e) {
                // nachricht passt nicht zur ABNF -> ERR schicken und auf die nächste warten.
                // ohne das try/catch würde der server bei jeder kaputten nachricht abstürzen
                send(out, Messages.error("Ungueltige Nachricht"));
                continue;
            }

            Messages ans;
            String action = msg.getAction();

            // BYE ist in jedem zustand erlaubt, deswegen vor dem switch
            if (action.equals("BYE")) {
                send(out, Messages.ok());   // erst ok schicken...
                break;                      // ...dann raus. (vorher war das andersrum und der client ist abgestürzt)
            }

            // je nach zustand gucken was erlaubt ist
            switch (zustand) {
                case VERBUNDEN -> {
                    // am anfang muss erstmal HELLO kommen
                    if (action.equals("HELLO")) {
                        ans = Messages.ok();
                        zustand = Zustand.BEGRUESST;
                    } else {
                        ans = Messages.error("Erst HELLO senden");
                    }
                }
                case BEGRUESST -> {
                    // jetzt muss angemeldet werden
                    if (!action.equals("AUTH")) {
                        ans = Messages.error("Nicht angemeldet");
                    } else if (RICHTIGE_PIN.equals(msg.getPin())) {
                        ans = Messages.ok();
                        zustand = Zustand.ANGEMELDET;
                    } else {
                        fehlversuche++;
                        if (fehlversuche >= MAX_PIN_VERSUCHE) {
                            // 3x falsch -> karte gesperrt, nach der antwort ist die verbindung zu
                            ans = Messages.error("PIN gesperrt");
                            zustand = Zustand.BEENDET;
                        } else {
                            ans = Messages.error("Falscher PIN");
                        }
                    }
                }
                case ANGEMELDET -> {
                    // erst hier darf man ans geld
                    switch (action) {
                        case "BAL?" -> ans = kontostand(msg.getAccount());
                        case "WD?" -> ans = abheben(msg.getAccount(), msg.getAmount());
                        case "HELLO", "AUTH" -> ans = Messages.error("Bereits angemeldet");
                        default -> ans = Messages.error("Unbekannte Anfrage");
                    }
                }
                // sollte nie passieren, aber java will dass jeder fall abgedeckt ist
                default -> ans = Messages.error("Interner Fehler");
            }

            send(out, ans);
        }
    }

    // ---------- anwendungslogik: was die bank wirklich macht ----------

    private Messages kontostand(String konto) {
        Double stand = konten.get(konto);   // gibt null wenns das konto nicht gibt
        if (stand == null) return Messages.error("Unbekanntes Konto");
        return Messages.okAmount(stand);
    }

    private Messages abheben(String konto, double betrag) {
        Double stand = konten.get(konto);
        if (stand == null) return Messages.error("Unbekanntes Konto");
        if (betrag <= 0) return Messages.error("Betrag muss groesser 0 sein");
        if (betrag > stand) return Messages.error("Kontostand zu niedrig");   // kein dispo :)
        konten.put(konto, stand - betrag);   // neuen kontostand speichern
        return Messages.okDispensed(betrag);
    }

    // eine antwort rausschicken
    private void send(BufferedWriter out, Messages msg) throws IOException {
        System.out.println("-> " + msg);
        out.write(new String(msg.encode(), StandardCharsets.UTF_8));
        out.write("\r\n");   // CRLF = nachrichtenende (framing), daran erkennt readLine() beim client das ende
        out.flush();         // BufferedWriter sammelt erst, ohne flush kommt beim client nix an
    }

    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 5000;
        new Server().start(port);
    }
}
