import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Scanner;

public class Servidor {

    static String[][] banco = {
      {"Elefante", "É um animal terrestre", "Tem tromba", "É o maior mamífero terrestre"},
      {"Brasil", "É um país", "Fica na América do Sul", "Tem a floresta Amazônica"},
      {"Violão", "É um objeto", "Produz som", "Tem 6 cordas"}
    };

    private static final Object travaJogo = new Object();
    private static final List<Jogador> jogadores = new ArrayList<>();
    private static boolean rodando = false;
    private static int rodada = 0;

    public static void main(String[] args) throws IOException {
        iniciarLeituraDoConsole();

        try (ServerSocket servidor = new ServerSocket(5555)) {
            System.out.println("Servidor ativo na porta 5555. Digite 'iniciar' para começar:");
            while (true) {
             Socket cliente = servidor.accept();
             Thread atendente = new Thread(() -> atenderCliente(cliente));
             atendente.start();
            }
        }
    }

    private static void iniciarLeituraDoConsole() {
      Thread console = new Thread(() -> {
           Scanner scanner = new Scanner(System.in);
           while (scanner.hasNextLine()) {
              if (scanner.nextLine().trim().equalsIgnoreCase("iniciar")) {
                 iniciarJogo();
                }
            }
        });
        console.setDaemon(true);
        console.start();
    }

    private static void iniciarJogo() {
        synchronized (travaJogo) {
            if (rodando) {
              System.out.println("O jogo já está em andamento.");
              return;
            }
            if (rodada >= banco.length) {
              System.out.println("A partida já foi finalizada.");
              return;
            }
            if (jogadores.isEmpty()) {
              System.out.println("Nenhum jogador conectado.");
              return;
            }
            rodando = true;
            for (Jogador jogador : jogadores) {
                jogador.dicasUsadas = 0;
            }
            notificarTodos("Jogo iniciado. Rodada 1/" + banco.length + "; peça DICA quando quiser uma dica.");
            System.out.println("Jogo iniciado.");
        }
    }

    private static void atenderCliente(Socket cliente) {
        Jogador jogador = null;
        try (Socket socket = cliente;
             BufferedReader entrada = new BufferedReader(
              new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter saida = new PrintWriter(
              new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true)) {

            String nome = entrada.readLine();
            if (nome == null || nome.trim().isEmpty()) {
                saida.println("Nome inválido.");
                return;
            }

            jogador = new Jogador(nome.trim());
            synchronized (travaJogo) {
                jogadores.add(jogador);
            }
            saida.println("Conectado como " + jogador.nome + ". Digite DICA, uma letra, uma palavra ou SAIR.");
            System.out.println("Jogador conectado: " + jogador.nome);

            String pedido;
            while ((pedido = entrada.readLine()) != null) {
                String resposta = processarPedido(jogador, pedido);
                saida.println(resposta);
                if (pedido.trim().equalsIgnoreCase("SAIR")) {
                    break;
                }
            }
        } catch (IOException e) {
            System.out.println("Falha na conexão com "
                + (jogador == null ? "um cliente" : jogador.nome) + ": " + e.getMessage());
        } finally {
            if (jogador != null) {
                synchronized (travaJogo) {
                    jogador.conectado = false;
                    notificarTodos(jogador.nome + " desconectou.");
                }
            }
        }
    }

    private static String processarPedido(Jogador jogador, String pedido) {
        synchronized (travaJogo) {
            String avisos = jogador.notificacoes.toString();
            jogador.notificacoes.setLength(0);

            String resposta = processarComando(jogador, pedido.trim());
            if (avisos.isEmpty()) {
                return resposta;
            }
            if (resposta.isEmpty()) {
                return avisos;
            }
            return avisos + " | " + resposta;
        }
    }

    private static String processarComando(Jogador jogador, String pedido) {
        if (pedido.equalsIgnoreCase("SAIR")) {
            return "Conexão encerrada.";
        }
        if (pedido.equalsIgnoreCase("DICA")) {
            if (!rodando) {
                return "O jogo ainda não começou.";
            }
            if (jogador.dicasUsadas >= 3) {
                return "Você já pediu as 3 dicas desta rodada.";
            }

            jogador.dicasUsadas++;
            return "[Rodada " + (rodada + 1) + "/" + banco.length
                + " - Dica " + jogador.dicasUsadas + "/3]: "
                + banco[rodada][jogador.dicasUsadas];
        }
        if (pedido.regionMatches(true, 0, "LETRA;", 0, 6)) {
            if (!rodando) {
                return "O jogo ainda não começou.";
            }
            String letra = pedido.substring(6).trim();
            if (letra.length() != 1) {
                return "Envie apenas uma letra após LETRA;.";
            }
            boolean encontrada = banco[rodada][0].toLowerCase(Locale.ROOT)
                .contains(letra.toLowerCase(Locale.ROOT));
            return encontrada ? "A letra aparece na resposta." : "A letra não aparece na resposta.";
        }
        if (pedido.regionMatches(true, 0, "PALAVRA;", 0, 8)) {
            if (!rodando) {
                return "O jogo ainda não começou.";
            }
            String palpite = pedido.substring(8).trim();
            if (palpite.isEmpty()) {
                return "Envie uma palavra após PALAVRA;.";
            }
            if (!palpite.equalsIgnoreCase(banco[rodada][0])) {
                return "Palpite incorreto. Tente novamente ou peça DICA.";
            }
            return registrarAcerto(jogador);
        }
        return "Comando inválido. Use DICA, LETRA;<letra>, PALAVRA;<resposta> ou SAIR.";
    }

    private static String registrarAcerto(Jogador jogador) {
        int ganho = Math.max(1, 4 - jogador.dicasUsadas);
        String evento = jogador.nome + " acertou " + banco[rodada][0] + " e ganhou " + ganho + " pontos.";
        jogador.pontos += ganho;
        notificarOutros(jogador, evento);

        rodada++;
        if (rodada >= banco.length) {
            rodando = false;
            String placar = montarPlacar();
            notificarOutros(jogador, placar);
            return evento + " " + placar;
        }

        for (Jogador participante : jogadores) {
            participante.dicasUsadas = 0;
        }
        String novaRodada = "Rodada " + (rodada + 1) + "/" + banco.length
            + " iniciada. Peça DICA quando quiser.";
        notificarOutros(jogador, novaRodada);
        return evento + " " + novaRodada;
    }

    private static String montarPlacar() {
        StringBuilder placar = new StringBuilder("Partida finalizada. Placar:");
        for (Jogador jogador : jogadores) {
            placar.append(" ").append(jogador.nome).append(": ").append(jogador.pontos).append(" pontos;");
        }
        return placar.toString();
    }

    private static void notificarTodos(String mensagem) {
        for (Jogador jogador : jogadores) {
            if (jogador.conectado) {
                adicionarNotificacao(jogador, mensagem);
            }
        }
    }

    private static void notificarOutros(Jogador autor, String mensagem) {
        for (Jogador jogador : jogadores) {
            if (jogador != autor && jogador.conectado) {
                adicionarNotificacao(jogador, mensagem);
            }
        }
    }

    private static void adicionarNotificacao(Jogador jogador, String mensagem) {
        if (jogador.notificacoes.length() > 0) {
            jogador.notificacoes.append(" | ");
        }
        jogador.notificacoes.append(mensagem);
    }

    private static final class Jogador {
        private final String nome;
        private final StringBuilder notificacoes = new StringBuilder();
        private int pontos = 0;
        private int dicasUsadas = 0;
        private boolean conectado = true;

        private Jogador(String nome) {
            this.nome = nome;
        }
    }
}
