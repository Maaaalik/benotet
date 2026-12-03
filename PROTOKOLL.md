# Protokoll Geldautomat (ATM) ↔ Bank

## Überblick

| Eigenschaft     | Wert                                                        |
|-----------------|-------------------------------------------------------------|
| Transport       | TCP, Bank = Server (Port 5000), Geldautomat = Client        |
| Kodierung       | ASCII-Text (UTF-8), Groß-/Kleinschreibung zählt             |
| Framing         | Delimiter-basiert: jede Nachricht endet mit CRLF (`\r\n`)   |
| Muster          | Request/Response: auf jede Anfrage folgt genau eine Antwort |
| Feldtrenner     | genau ein Leerzeichen (SP)                                  |

## Format (ABNF, RFC 5234)

```abnf
; ---------- Grundzeichen ----------
CRLF    = %x0D.0A
SP      = %x20
DIGIT   = %x30-39
ALPHA   = %x41-5A / %x61-7A
VCHAR   = %x21-7E

message  = ( request / response ) CRLF

amount   = 1*DIGIT [ "." 2DIGIT ]        ; 10 oder 10.00
pin      = 4*6DIGIT                      ; 4..6 Ziffern
acc      = 6*20( ALPHA / DIGIT )         ; Konto-ID

; ---------- Requests (ATM -> Bank) ----------
request  = hello / auth / bal / wd / bye
hello    = %s"HELLO"
auth     = %s"AUTH" SP pin
bal      = %s"BAL?" SP acc
wd       = %s"WD?" SP acc SP amount
bye      = %s"BYE"

; ---------- Responses (Bank -> ATM) ----------
response = ok / ok_amt / ok_wd / err
ok       = %s"OK"
ok_amt   = %s"OK" SP amount              ; Kontostand
ok_wd    = %s"OK" SP %s"DISPENSED" SP amount
err      = %s"ERR" SP reason
reason   = 1*( VCHAR / SP )              ; freie Kurzbeschreibung
```

## Bedeutung der Nachrichten

| Nachricht                | Richtung    | Bedeutung                                  |
|--------------------------|-------------|--------------------------------------------|
| `HELLO`                  | ATM → Bank  | Sitzung beginnen                           |
| `AUTH <pin>`             | ATM → Bank  | Anmeldung mit PIN                          |
| `BAL? <acc>`             | ATM → Bank  | Kontostand abfragen                        |
| `WD? <acc> <amount>`     | ATM → Bank  | Betrag abheben                             |
| `BYE`                    | ATM → Bank  | Sitzung beenden                            |
| `OK`                     | Bank → ATM  | Bestätigung (HELLO, AUTH, BYE)             |
| `OK <amount>`            | Bank → ATM  | Antwort auf BAL?: aktueller Kontostand     |
| `OK DISPENSED <amount>`  | Bank → ATM  | Antwort auf WD?: Betrag wurde ausgezahlt   |
| `ERR <reason>`           | Bank → ATM  | Fehler, Grund im Klartext                  |

## Zustände der Bank (pro Verbindung)

```
             HELLO                 AUTH (PIN richtig)
VERBUNDEN ─────────► BEGRUESST ─────────────────────► ANGEMELDET
                        │                                 │  BAL? / WD?
                        │ AUTH falsch (3. Mal)            └──────┘
                        ▼
                     BEENDET  ◄──── BYE (in jedem Zustand erlaubt)
```

| Zustand     | erlaubte Anfragen      | sonst                                     |
|-------------|------------------------|-------------------------------------------|
| VERBUNDEN   | HELLO, BYE             | `ERR Erst HELLO senden`                   |
| BEGRUESST   | AUTH, BYE              | `ERR Nicht angemeldet`                    |
| ANGEMELDET  | BAL?, WD?, BYE         | `ERR Bereits angemeldet` (HELLO/AUTH)     |

Nach `BYE` (Antwort `OK`) oder `ERR PIN gesperrt` schließt die Bank die TCP-Verbindung.
Eine Nachricht, die nicht der ABNF entspricht, wird mit `ERR Ungueltige Nachricht` beantwortet; der Zustand ändert sich nicht.

## Szenarien

**1. Erfolgreiche Abhebung**
```
ATM                         Bank
 │──── HELLO ──────────────►│
 │◄─── OK ──────────────────│
 │──── AUTH 1234 ──────────►│
 │◄─── OK ──────────────────│
 │──── BAL? DE12345 ───────►│
 │◄─── OK 1000.00 ──────────│
 │──── WD? DE12345 200.00 ─►│
 │◄─── OK DISPENSED 200.00 ─│
 │──── BYE ────────────────►│
 │◄─── OK ──────────────────│   (Bank schließt Verbindung)
```

**2. Falsche PIN, beim zweiten Versuch richtig**
```
 │──── AUTH 0000 ──────────►│
 │◄─── ERR Falscher PIN ────│
 │──── AUTH 1234 ──────────►│
 │◄─── OK ──────────────────│
```

**3. PIN dreimal falsch**
```
 │──── AUTH 1111 ──────────►│   ◄── ERR Falscher PIN
 │──── AUTH 2222 ──────────►│   ◄── ERR Falscher PIN
 │──── AUTH 3333 ──────────►│
 │◄─── ERR PIN gesperrt ────│   (Bank schließt Verbindung)
```

**4. Kontostand zu niedrig**
```
 │──── WD? DE12345 5000.00 ►│
 │◄─── ERR Kontostand zu niedrig
```

**5. Unbekanntes Konto**
```
 │──── BAL? XX99999 ───────►│
 │◄─── ERR Unbekanntes Konto│
```
