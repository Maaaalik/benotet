package messages.codec;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/*
 * Das ist unser Codec, also das Ding was zwischen "Java-Objekt" und "Bytes die übers Netz gehen" übersetzt.
 * encode() = Objekt -> Bytes (zum Senden)
 * decode() = Bytes -> Objekt (nach dem Empfangen)
 *
 * Wir machen die OO-Variante aus den Folien: encode ist eine normale Methode am Objekt,
 * decode ist static weil wir da ja noch kein Objekt haben, das wird erst daraus gebaut.
 *
 * Liegt in nem eigenen Package (messages.codec), weil Client UND Server den brauchen
 * und den einfach importieren können (Folien Package-Struktur).
 *
 * Die ABNF von Folie 9 nochmal zum Nachschauen:
 *   request  = hello / auth / bal / wd / bye
 *   response = ok / ok_amt / ok_wd / err
 *   amount   = 1*DIGIT [ "." 2DIGIT ]     -> z.B. 10 oder 10.00
 *   pin      = 4*6DIGIT                   -> 4 bis 6 ziffern
 *   acc      = 6*20( ALPHA / DIGIT )      -> 6 bis 20 buchstaben/ziffern
 *   reason   = 1*( VCHAR / SP )           -> normaler text, keine umlaute
 *
 * Wichtig: encode() hängt KEIN \r\n hinten dran. Das macht der der sendet (Client/Server),
 * weil das Zeilenende zum Framing gehört und nicht zur Nachricht selbst.
 */
public class Messages {

    // Die Regeln aus der ABNF als Regex, damit wir prüfen können ob ein Wert passt.
    // [0-9]+         = eine oder mehr ziffern
    // (\.[0-9]{2})?  = optional ein punkt mit genau 2 ziffern danach
    // {4,6}          = 4 bis 6 mal
    // \x20-\x7E      = alle normalen ASCII zeichen inkl. leerzeichen (= VCHAR / SP)
    private static final String AMOUNT = "[0-9]+(\\.[0-9]{2})?";
    private static final String PIN    = "[0-9]{4,6}";
    private static final String ACC    = "[A-Za-z0-9]{6,20}";
    private static final String REASON = "[\\x20-\\x7E]+";

    private String action;  // "HELLO", "AUTH", "BAL?", "WD?", "BYE", "OK", "OK_AMT", "OK_WD", "ERR"
    private String pin;     // nur bei AUTH. String statt int, sonst wird aus "0123" einfach 123 und das ist laut ABNF falsch
    private String account; // bei BAL? und WD?
    private double amount;  // bei WD?, OK_AMT und OK_WD
    private String err;     // nur bei ERR, der fehlertext

    // Konstruktor ist private, man soll die Nachrichten nur über die Methoden unten bauen.
    // Vorher hatten wir new Messages("ERR", "...") und new Messages("BAL?", "...") mit dem gleichen
    // Konstruktor und mussten dann drin unterscheiden was der zweite String jetzt ist. So ist das klarer.
    private Messages(String action) {
        this.action = action;
    }

    // ---------- Anfragen vom Automaten an die Bank ----------

    // "hallo bank, ich bin da"
    public static Messages hello() { return new Messages("HELLO"); }

    // anmelden mit pin
    public static Messages auth(String pin) {
        Messages m = new Messages("AUTH");
        m.pin = pin;
        return m;
    }

    // "wie viel ist auf dem konto?"
    public static Messages balance(String account) {
        Messages m = new Messages("BAL?");
        m.account = account;
        return m;
    }

    // "ich will betrag X von konto Y abheben"
    public static Messages withdraw(String account, double amount) {
        Messages m = new Messages("WD?");
        m.account = account;
        m.amount = amount;
        return m;
    }

    // "tschüss"
    public static Messages bye() { return new Messages("BYE"); }

    // ---------- Antworten von der Bank an den Automaten ----------

    // simples ok (auf HELLO, AUTH, BYE)
    public static Messages ok() { return new Messages("OK"); }

    // ok + kontostand (antwort auf BAL?)
    public static Messages okAmount(double amount) {
        Messages m = new Messages("OK_AMT");
        m.amount = amount;
        return m;
    }

    // ok + wie viel ausgezahlt wurde (antwort auf WD?)
    public static Messages okDispensed(double amount) {
        Messages m = new Messages("OK_WD");
        m.amount = amount;
        return m;
    }

    // irgendwas ging schief, reason sagt was
    public static Messages error(String reason) {
        Messages m = new Messages("ERR");
        m.err = reason;
        return m;
    }

    public String getAction()  { return action; }
    public String getPin()     { return pin; }
    public String getAccount() { return account; }
    public double getAmount()  { return amount; }
    public String getErr()     { return err; }

    // ---------- encode: Objekt -> Bytes ----------

    public byte[] encode() {
        String s;
        // switch mit -> ist die neue kurze schreibweise, da braucht man kein break mehr
        switch (action) {
            case "HELLO"  -> s = "HELLO";
            case "AUTH"   -> s = "AUTH " + check(pin, PIN, "PIN");
            case "BAL?"   -> s = "BAL? " + check(account, ACC, "Konto");
            case "WD?"    -> s = "WD? " + check(account, ACC, "Konto") + " " + fmt(amount);
            case "BYE"    -> s = "BYE";
            case "OK"     -> s = "OK";
            case "OK_AMT" -> s = "OK " + fmt(amount);
            case "OK_WD"  -> s = "OK DISPENSED " + fmt(amount);
            case "ERR"    -> s = "ERR " + check(err, REASON, "Fehlertext");
            default -> throw new IllegalArgumentException("Unbekannte Aktion: " + action);
        }
        // UTF-8 immer dazuschreiben, sonst nimmt Java das was das Betriebssystem will
        // und dann kanns sein dass Client und Server unterschiedlich kodieren
        return s.getBytes(StandardCharsets.UTF_8);
    }

    // ---------- decode: Bytes -> Objekt ----------

    public static Messages decode(byte[] bytes) {
        String s = new String(bytes, StandardCharsets.UTF_8);
        // an leerzeichen aufteilen. "WD? DE12345 50.00" -> ["WD?", "DE12345", "50.00"]
        // das -1 sorgt dafür dass leere teile nicht weggeworfen werden,
        // so fällt z.B. "AUTH  1234" (zwei leerzeichen) auf und wird abgelehnt
        String[] p = s.split(" ", -1);

        // die ohne parameter kann man direkt vergleichen
        if (s.equals("HELLO")) return hello();
        if (s.equals("BYE"))   return bye();
        if (s.equals("OK"))    return ok();

        // bei den anderen schauen wir aufs erste wort UND ob die anzahl teile stimmt.
        // vorher hatten wir startsWith("AUTH"), da ging dann auch "AUTHX 1234" durch
        if (p[0].equals("AUTH") && p.length == 2) {
            return auth(check(p[1], PIN, "PIN"));
        }
        if (p[0].equals("BAL?") && p.length == 2) {
            return balance(check(p[1], ACC, "Konto"));
        }
        if (p[0].equals("WD?") && p.length == 3) {
            check(p[1], ACC, "Konto");
            return withdraw(p[1], parseAmount(p[2]));
        }
        // "OK DISPENSED 200.00" hat 3 teile, "OK 1000.00" hat 2, dadurch kommen die sich nicht in die quere
        if (p[0].equals("OK") && p.length == 3 && p[1].equals("DISPENSED")) {
            return okDispensed(parseAmount(p[2]));
        }
        if (p[0].equals("OK") && p.length == 2) {
            return okAmount(parseAmount(p[1]));
        }
        if (s.startsWith("ERR ")) {
            // alles nach "ERR " ist der grund, der darf ja leerzeichen haben
            // "ERR Falscher PIN" -> "Falscher PIN"
            return error(check(s.substring(4), REASON, "Fehlertext"));
        }
        // passt zu nix -> keine gültige nachricht
        throw new IllegalArgumentException("Unbekanntes Format: " + s);
    }

    // ---------- kleine helfer ----------

    // betrag immer mit punkt und 2 nachkommastellen, also 50 -> "50.00"
    // Locale.US weil auf nem deutschen rechner sonst "50,00" rauskommt und das ist laut ABNF falsch
    private static String fmt(double amount) {
        if (amount < 0) throw new IllegalArgumentException("Betrag darf nicht negativ sein");
        return String.format(Locale.US, "%.2f", amount);
    }

    // erst prüfen obs zur ABNF passt, dann umwandeln.
    // Double.parseDouble alleine würde auch "-5" oder "1e3" schlucken
    private static double parseAmount(String s) {
        return Double.parseDouble(check(s, AMOUNT, "Betrag"));
    }

    // schaut ob value zum regex passt. wenn ja kommt value einfach zurück, wenn nein gibts ne exception.
    // die exception fängt dann der server ab und schickt ERR zurück
    private static String check(String value, String regex, String name) {
        if (value == null || !value.matches(regex)) {
            throw new IllegalArgumentException("Ungueltiger Wert fuer " + name + ": " + value);
        }
        return value;
    }

    // damit man bei System.out.println(msg) direkt den protokoll-text sieht und nicht sowas wie Messages@1a2b3c
    @Override
    public String toString() {
        return new String(encode(), StandardCharsets.UTF_8);
    }
}
