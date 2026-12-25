package fshmn.lab.client;

import fshmn.lab.common.LabException;
import fshmn.lab.common.Message;
import fshmn.lab.common.Protocol;
import fshmn.lab.rmi.LabRemote;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * DEMONSTRIMI I TESTIT KRYESOR mbi rrjet:
 * "Për dy pajisje të një lloji aplikojnë pesë përdorues për të njëjtin interval; pranohen maksimumi dy."
 *
 * <p>Nis 5 klientë RMI në 5 thread-e. Secili lidhet dhe identifikohet, pastaj të gjithë presin te një
 * {@link CountDownLatch} ("pistoleta e nisjes") dhe dërgojnë RESERVE në të njëjtin moment.</p>
 *
 * <pre>
 * java -cp ... fshmn.lab.client.ConcurrencyDemo [host] [port] [--type "Mikroskop optik"] [--users 5] [--keep]
 * </pre>
 */
public final class ConcurrencyDemo {

    private record Outcome(String user, boolean accepted, Long reservationId, String detail, long millis) {
    }

    public static void main(String[] args) throws Exception {
        String host = "localhost";
        int port = LabRemote.DEFAULT_PORT;
        String typeName = "Mikroskop optik";
        int users = 5;
        boolean keep = false;
        List<String> positional = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--type" -> typeName = args[++i];
                case "--users" -> users = Integer.parseInt(args[++i]);
                case "--keep" -> keep = true;
                default -> positional.add(args[i]);
            }
        }
        if (!positional.isEmpty()) {
            host = positional.get(0);
        }
        if (positional.size() > 1) {
            port = Integer.parseInt(positional.get(1));
        }

        LocalDateTime start = LocalDateTime.now().plusDays(1).withHour(10).withMinute(0).withSecond(0).withNano(0);
        LocalDateTime end = start.plusHours(2);
        String s = Protocol.format(start);
        String e = Protocol.format(end);

        long typeId;
        try (RmiLabClient probe = new RmiLabClient(host, port)) {
            probe.login("student1", "student123");
            List<Message> types = probe.callList(Protocol.TYPE_LIST, Message.of("search", typeName));
            if (types.isEmpty()) {
                System.out.println("Nuk u gjet lloji '" + typeName + "'");
                return;
            }
            Message t = types.get(0);
            typeId = t.requireLong("id");
            Message av = probe.callObject(Protocol.AVAILABILITY, Message.of("typeId", typeId, "start", s, "end", e));
            System.out.println("==================================================================");
            System.out.printf(" Pajisja: %s  | njësi operative: %s | të lira në interval: %s%n",
                    t.getString("name"), t.get("operationalUnits"), av.get("freeUnits"));
            System.out.printf(" Intervali: %s – %s | përdorues njëkohësisht: %d%n",
                    TablePrinter.format(s), TablePrinter.format(e), users);
            System.out.println("==================================================================");
            probe.logout();
        }

        ExecutorService pool = Executors.newFixedThreadPool(users);
        CountDownLatch ready = new CountDownLatch(users);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Outcome>> futures = new ArrayList<>();
        for (int i = 1; i <= users; i++) {
            String username = "student" + i;
            final String h = host;
            final int p = port;
            futures.add(pool.submit(() -> {
                try (RmiLabClient c = new RmiLabClient(h, p)) {
                    c.login(username, "student123");
                    ready.countDown();
                    go.await(); // të gjithë nisen në të njëjtin moment
                    long t0 = System.nanoTime();
                    try {
                        Message r = c.callObject(Protocol.RESERVE, Message.of("typeId", typeId, "start", s, "end", e,
                                "purpose", "Demo konkurrence"));
                        return new Outcome(username, true, r.requireLong("id"),
                                "njësia " + r.getString("inventoryCode"), (System.nanoTime() - t0) / 1_000_000);
                    } catch (LabException ex) {
                        return new Outcome(username, false, null, ex.code() + ": " + ex.getMessage(),
                                (System.nanoTime() - t0) / 1_000_000);
                    }
                } catch (IOException ex) {
                    ready.countDown();
                    return new Outcome(username, false, null, "Gabim rrjeti: " + ex.getMessage(), 0);
                }
            }));
        }
        ready.await();
        System.out.println("Të gjithë klientët janë të lidhur. NISJA!\n");
        go.countDown();

        int accepted = 0;
        List<Outcome> outcomes = new ArrayList<>();
        for (Future<Outcome> f : futures) {
            Outcome o = f.get();
            outcomes.add(o);
            if (o.accepted()) {
                accepted++;
            }
            System.out.printf("  %-9s → %-9s (%3d ms) %s%n", o.user(), o.accepted() ? "PRANUAR" : "REFUZUAR",
                    o.millis(), o.accepted() ? "rezervimi #" + o.reservationId() + ", " + o.detail() : o.detail());
        }
        pool.shutdown();
        System.out.println("\nRezultati: " + accepted + " të pranuara, " + (users - accepted) + " të refuzuara.");

        if (!keep) {
            for (Outcome o : outcomes) {
                if (o.accepted()) {
                    try (RmiLabClient c = new RmiLabClient(host, port)) {
                        c.login(o.user(), "student123");
                        c.call(Protocol.RESERVATION_CANCEL, Message.of("reservationId", o.reservationId()));
                    }
                }
            }
            System.out.println("(Rezervimet e demonstrimit u anuluan – përdorni --keep për t'i ruajtur.)");
        }
    }
}
