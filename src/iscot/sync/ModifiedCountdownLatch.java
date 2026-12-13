package iscot.sync;

// sincronizaçao por contador:permite esperar ate q varias tarefas
// terminem c um limite max de espera
public class ModifiedCountdownLatch {
    private int count;

    public ModifiedCountdownLatch(int count) {
        if(count < 0) {
            throw new IllegalArgumentException("O contador não pode ser negativo");
        }

        this.count = count;
    }

    // menos uma tarefa em falta; qd chega a 0 acorda quem está no await
    public synchronized void countdown() {
        if (count > 0) {
            count--;

            if (count == 0) {
                notifyAll();
            }
        }
    }

    // espera ate o contador chegar a 0 ou passarem waitPeriod ms
    // nao diz qual dos dois aconteceu, por isso o EventRouter verifica as entregas depois
    public synchronized void await(int waitPeriod) throws InterruptedException {
        if (waitPeriod < 0) {
            throw new IllegalArgumentException("O tempo de espera não pode ser negativo");
        }

        long startTime = System.nanoTime();
        long timeoutNanos = waitPeriod * 1_000_000L;

        // while pq a thread pode acordar sem o contador estar a 0
        // em cada volta espera só o tempo q ainda falta, e nao o tempo todo outra vez
        while (count > 0) {
            long elapsedTime = System.nanoTime() - startTime;
            long remainingNanos = timeoutNanos - elapsedTime;

            if (remainingNanos <= 0) {
                return;
            }

            long remainingMillis = remainingNanos / 1_000_000L;
            int remainingNanosParte = (int) (remainingNanos % 1_000_000L);

            // liberta o lock enquanto espera, senao ninguem conseguia fazer countdown
            wait(remainingMillis, remainingNanosParte);
        }
    }

    // teste rapido: 2 countdowns, a espera deve acabar ao fim de cerca de 1s (antes do timeout de 3s)
    public static void main(String[] args) throws InterruptedException {
        ModifiedCountdownLatch latch = new ModifiedCountdownLatch(2);

        Thread waitingThread = new Thread(() -> {
            long startTime = System.currentTimeMillis();

            try {
                System.out.println("A thread vai esperar");
                latch.await(3000);

                long elapedMillis = System.currentTimeMillis() - startTime;
                System.out.println("A espera terminou após " + elapedMillis + "ms");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                System.err.println("A thread de espera foi interrompida");
            }
        });

        waitingThread.start();

        Thread.sleep(500);
        System.out.println("Primeiro countdown");
        latch.countdown();

        Thread.sleep(500);
        System.out.println("Segundo countdown");
        latch.countdown();

        waitingThread.join();
    }
}
