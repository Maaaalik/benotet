# Rechnernetze – Geldautomat & Bank-Server

Protokollbeschreibung: siehe [PROTOKOLL.md](PROTOKOLL.md).

## Aufbau

| Package            | Inhalt                                              | Aufgabe |
|--------------------|-----------------------------------------------------|---------|
| `messages.codec`   | `Messages` – Nachrichten + encode/decode            | 1       |
| `src/test/...`     | `MessagesTest` – JUnit-5-Tests für encode/decode    | 1       |
| `messages.stub`    | `BankStub`, `AtmStub` – Testprogramme ohne Logik    | 2       |
| `messages.server`  | `Server` – Bank mit Zustandsautomat und Konten      | 4       |
| `messages.client`  | `Client` – Geldautomat mit PIN-Eingabe und Menü     | 4       |

## Bauen und testen

```bash
mvn test        # führt die Unit-Tests aus
mvn compile     # übersetzt nach target/classes
```

In IntelliJ/VS Code: `MessagesTest` öffnen → Run.

## Starten

Immer zuerst den Server, dann den Client (zwei Terminals):

```bash
# Aufgabe 2: Stubs
java -cp target/classes messages.stub.BankStub 5000
java -cp target/classes messages.stub.AtmStub localhost 5000
#   dann "all" eingeben -> sendet jeden Nachrichtentyp einmal

# Aufgabe 4: echte Logik
java -cp target/classes messages.server.Server 5000
java -cp target/classes messages.client.Client localhost 5000 DE12345
#   PIN: 1234, Konten: DE12345 (1000.00), DE67890 (250.00)
```

Auf zwei Rechnern: statt `localhost` die IP-Adresse des Bank-Rechners angeben
(Windows: `ipconfig`, Linux/macOS: `ip addr` bzw. `ifconfig`). Ggf. Port 5000 in der Firewall freigeben.

## Wireshark-Traces (Aufgabe 3)

1. Wireshark starten und die richtige Schnittstelle wählen:
   - beide Programme auf einem Rechner → **Loopback** (`lo` bzw. „Adapter for loopback traffic capture“;
     unter Windows nur vorhanden, wenn Npcap mit Loopback-Unterstützung installiert ist)
   - zwei Rechner → WLAN- bzw. Ethernet-Schnittstelle
2. Aufzeichnung starten, oben als Anzeigefilter `tcp.port == 5000` eintragen.
3. Server und Client starten und ein Szenario durchspielen, dann Aufzeichnung stoppen.
4. Ein Paket rechtsklicken → **Folgen → TCP-Stream**: zeigt den ganzen Dialog als Text.
5. **Datei → Speichern unter…** → Format `pcapng`, z. B. `trace_erfolgreiche_abhebung.pcapng`.

Sinnvolle Traces für die Abgabe (je eine Datei):
- `AtmStub` mit `all` gegen `BankStub` → alle Nachrichtentypen
- Erfolgreiche Abhebung (Client gegen Server)
- Falsche PIN / PIN gesperrt
- Kontostand zu niedrig

Was man im Trace sieht: TCP-Handshake (SYN, SYN-ACK, ACK), danach pro Nachricht ein Segment mit
`PSH`-Flag, dessen Nutzdaten auf `0d 0a` (CRLF) enden, und am Ende der Verbindungsabbau (FIN).
