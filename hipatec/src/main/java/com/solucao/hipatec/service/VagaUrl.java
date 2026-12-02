package com.solucao.hipatec.service;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/** Validação lexical, sem DNS ou acesso à rede. Não corrige a entrada. */
public final class VagaUrl {
    private VagaUrl() {}
    private static final Set<String> INTERNOS = Set.of("localhost", "local", "localdomain", "internal", "intranet", "lan", "home", "onion", "test", "invalid");
    public static boolean valida(String valor) {
        if (valor == null || valor.isEmpty()) return true;
        if (valor.length() > 1000 || !valor.startsWith("https://") ||
            valor.codePoints().anyMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.isISOControl(c) || Character.getType(c) == Character.FORMAT) ||
            valor.chars().anyMatch(c -> "<>\"{}|^`[]\\".indexOf(c) >= 0) || valor.matches("(?i).*%(?:0[0-9a-f]|1[0-9a-f]|7f).*")) return false;
        try {
            URI uri = new URI(valor);
            String host = uri.getHost();
            if (host == null || uri.getRawUserInfo() != null || uri.getRawAuthority().contains("@")) return false;
            // Somente nomes DNS explícitos: evita todas as representações IP alternativas do WHATWG.
            host = host.toLowerCase(Locale.ROOT);
            if (host.length() > 253 || host.endsWith(".") || host.contains(":") || !host.contains(".")) return false;
            String[] labels = host.split("\\.", -1);
            for (String label : labels) {
                if (!label.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")) return false;
            }
            String tld = labels[labels.length - 1];
            if (!tld.matches("[a-z]{2,63}") || INTERNOS.contains(tld) || host.endsWith(".home.arpa")) return false;
            int port = uri.getPort();
            String authority = uri.getRawAuthority();
            if (!authority.equalsIgnoreCase(host + (port == -1 ? "" : ":" + port))) return false;
            return port == -1 || (port >= 1 && port <= 65535);
        } catch (Exception e) { return false; }
    }
    public static String paraLeitura(String valor) {
        return valor != null && !valor.isEmpty() && valida(valor) ? valor : null;
    }
}
