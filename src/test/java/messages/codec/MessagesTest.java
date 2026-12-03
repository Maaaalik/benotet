package messages.codec;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/*
 * Unit-Tests für encode/decode (Aufgabe 1).
 *
 * Wie das funktioniert: jede methode mit @Test ist ein eigener test.
 * JUnit ruft die alle auf, und wenn irgendwo ein assert nicht stimmt ist der test rot.
 *   assertEquals(erwartet, tatsächlich)  -> beide müssen gleich sein
 *   assertThrows(Exception, () -> ...)   -> der code muss die exception werfen, sonst rot
 *
 * Ausführen: "mvn test" im terminal oder in IntelliJ auf den grünen pfeil neben der klasse.
 * Das package ist das gleiche wie beim codec, nur halt unter src/test statt src/main.
 */
class MessagesTest {

    // zwei mini helfer damit wir nicht überall das getBytes/new String hinschreiben müssen
    private static String enc(Messages m) {
        return new String(m.encode(), StandardCharsets.UTF_8);
    }

    private static Messages dec(String s) {
        return Messages.decode(s.getBytes(StandardCharsets.UTF_8));
    }

    // ---------- encode: kommt genau der text aus der ABNF raus? ----------

    @Test
    void encodeRequests() {
        assertEquals("HELLO", enc(Messages.hello()));
        assertEquals("AUTH 1234", enc(Messages.auth("1234")));
        assertEquals("BAL? DE12345", enc(Messages.balance("DE12345")));
        assertEquals("WD? DE12345 200.00", enc(Messages.withdraw("DE12345", 200)));
        assertEquals("BYE", enc(Messages.bye()));
    }

    @Test
    void encodeResponses() {
        assertEquals("OK", enc(Messages.ok()));
        assertEquals("OK 1000.00", enc(Messages.okAmount(1000)));
        assertEquals("OK DISPENSED 50.50", enc(Messages.okDispensed(50.5)));
        assertEquals("ERR Falscher PIN", enc(Messages.error("Falscher PIN")));
    }

    // checkt dass immer punkt + 2 nachkommastellen rauskommen, auch auf nem deutschen system
    @Test
    void encodeBetragImmerMitPunktUndZweiNachkommastellen() {
        assertEquals("OK 0.10", enc(Messages.okAmount(0.1)));
        assertEquals("OK 12.35", enc(Messages.okAmount(12.345)));   // wird gerundet
    }

    // ---------- decode: landen die werte im richtigen feld? ----------

    @Test
    void decodeAuth() {
        Messages m = dec("AUTH 0123");
        assertEquals("AUTH", m.getAction());
        assertEquals("0123", m.getPin());   // die 0 vorne muss bleiben (deswegen pin als String)
    }

    @Test
    void decodeBalance() {
        Messages m = dec("BAL? DE12345");
        assertEquals("BAL?", m.getAction());
        assertEquals("DE12345", m.getAccount());
    }

    @Test
    void decodeWithdraw() {
        Messages m = dec("WD? DE12345 75.25");
        assertEquals("WD?", m.getAction());
        assertEquals("DE12345", m.getAccount());
        // bei double immer mit toleranz vergleichen (das 0.001), weil kommazahlen nie ganz exakt sind
        assertEquals(75.25, m.getAmount(), 0.001);
    }

    // laut ABNF ist der teil nach dem punkt optional, "10" muss also auch gehen
    @Test
    void decodeWithdrawOhneNachkommastellen() {
        assertEquals(10.0, dec("WD? DE12345 10").getAmount(), 0.001);
    }

    // die drei OK-varianten dürfen sich nicht verwechseln
    @Test
    void decodeOkVarianten() {
        assertEquals("OK", dec("OK").getAction());
        assertEquals("OK_AMT", dec("OK 1000.00").getAction());
        assertEquals("OK_WD", dec("OK DISPENSED 200.00").getAction());
        assertEquals(200.0, dec("OK DISPENSED 200.00").getAmount(), 0.001);
    }

    @Test
    void decodeError() {
        Messages m = dec("ERR Kontostand zu niedrig");
        assertEquals("ERR", m.getAction());
        assertEquals("Kontostand zu niedrig", m.getErr());   // mit leerzeichen drin
    }

    // ---------- round-trip: encode und dann wieder decode muss das gleiche ergeben ----------

    // das ist eigentlich der wichtigste test: wenn das für alle typen klappt,
    // passen encode und decode zusammen
    @Test
    void roundTripAlleNachrichtentypen() {
        Messages[] alle = {
                Messages.hello(), Messages.auth("123456"), Messages.balance("ABCDEF"),
                Messages.withdraw("DE12345", 20), Messages.bye(), Messages.ok(),
                Messages.okAmount(999.99), Messages.okDispensed(20), Messages.error("Nicht angemeldet")
        };
        for (Messages m : alle) {
            assertEquals(enc(m), enc(Messages.decode(m.encode())), "Round-Trip fuer " + m.getAction());
        }
    }

    // ---------- kaputte nachrichten müssen abgelehnt werden ----------

    @Test
    void ungueltigePinWirdAbgelehnt() {
        assertThrows(IllegalArgumentException.class, () -> dec("AUTH 12"));        // zu kurz
        assertThrows(IllegalArgumentException.class, () -> dec("AUTH 1234567"));   // zu lang
        assertThrows(IllegalArgumentException.class, () -> dec("AUTH 12a4"));      // buchstabe drin
        assertThrows(IllegalArgumentException.class, () -> Messages.auth("12").encode());  // auch beim senden
    }

    @Test
    void ungueltigesKontoWirdAbgelehnt() {
        assertThrows(IllegalArgumentException.class, () -> dec("BAL? DE1"));       // unter 6 zeichen
        assertThrows(IllegalArgumentException.class, () -> dec("BAL? DE-12345"));  // bindestrich nicht erlaubt
    }

    @Test
    void ungueltigerBetragWirdAbgelehnt() {
        assertThrows(IllegalArgumentException.class, () -> dec("WD? DE12345 -5"));    // negativ
        assertThrows(IllegalArgumentException.class, () -> dec("WD? DE12345 1e3"));   // hätte parseDouble sonst geschluckt
        assertThrows(IllegalArgumentException.class, () -> dec("WD? DE12345 3.5"));   // nur 1 nachkommastelle
        assertThrows(IllegalArgumentException.class, () -> dec("WD? DE12345 3,50"));  // komma statt punkt
        assertThrows(IllegalArgumentException.class, () -> Messages.withdraw("DE12345", -1).encode());
    }

    @Test
    void falscheAnzahlFelderWirdAbgelehnt() {
        assertThrows(IllegalArgumentException.class, () -> dec("WD? DE12345"));   // betrag fehlt
        assertThrows(IllegalArgumentException.class, () -> dec("BAL?"));          // konto fehlt
        assertThrows(IllegalArgumentException.class, () -> dec("AUTH  1234"));    // zwei leerzeichen
    }

    @Test
    void unbekannteNachrichtWirdAbgelehnt() {
        assertThrows(IllegalArgumentException.class, () -> dec("FOO"));
        assertThrows(IllegalArgumentException.class, () -> dec(""));
        assertThrows(IllegalArgumentException.class, () -> dec("hello"));   // %s"HELLO" in der ABNF heißt: groß/klein zählt
    }
}
