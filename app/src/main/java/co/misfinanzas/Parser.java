package co.misfinanzas;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Convierte un SMS del banco en un movimiento. No depende de Android, para poder probarlo aparte. */
class Parser {
    static final int GASTO = 1, INGRESO = 2, TRANSFERENCIA = 3, RETIRO = 4, RECHAZADO = 5;

    static class Mov { int tipo; String banco; long centavos; String comercio; }

    private static final String NUM = "(\\d[\\d.,]*\\d|\\d)";
    private static final Pattern RECHAZO = Pattern.compile("no te alcanzo[^\\d$]{0,30}\\$?\\s*" + NUM);
    private static final String QUE = "\\b(pagaste|compraste|transferiste|enviaste|retiraste|sacaste|recibiste"
            + "|te envio|te enviaron|te transfirio|te transfirieron|te llego|te llegaron|te consignaron|te paso|te pasaron|hiciste un pago|hiciste una compra)\\b";
    /** En orden: monto con $ cerca; monto pegado al verbo; monto con $ lejos (nombre en medio); monto sin $. */
    private static final Pattern[] VERBOS = {
            Pattern.compile(QUE + "([^\\d$]{0,45})\\$\\s*" + NUM),
            Pattern.compile(QUE + "(\\s+(?:por\\s+)?)" + NUM + "(?![\\d*])"),
            Pattern.compile(QUE + "((?:(?!\\.\\s)[^$]){0,160})\\$\\s*" + NUM),
            Pattern.compile(QUE + "([^\\d$*]{0,45})" + NUM)};
    private static final Pattern DE_ANTES = Pattern.compile("\\bde\\s+(.+?)(?=\\s+en tu\\b|\\s+por\\s*$|,|\\s*$)");
    private static final Pattern A_ANTES = Pattern.compile("\\ba\\s+(.+?)(?=\\s+desde\\b|\\s+por\\s*$|,|\\s*$)");
    private static final Pattern EN = Pattern.compile("^\\s*(?:pesos\\s+)?en\\s+(.+?)(?=\\s+con tu\\b|,?\\s+el \\d|,|\\.\\s|\\.?$)");
    private static final Pattern DESTINO = Pattern.compile("\\ba\\s+(.+?)(?=,?\\s+el \\d|\\.\\s|\\.?$)");
    private static final Pattern ORIGEN = Pattern.compile("\\bde\\s+(.+?)(?=\\s+en tu\\b|,?\\s+el \\d|,|\\.\\s|\\.?$)");

    static String plano(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .replaceAll("\\s+", " ").trim();
    }

    static String banco(String remitente, String texto) {
        String r = remitente == null ? "" : remitente.replaceAll("\\s", "");
        // Los bancos escriben desde codigos cortos; un celular normal imitando al banco se ignora.
        if (!r.matches("\\d{3,6}")) return null;
        String t = plano(texto).toLowerCase(Locale.ROOT);
        if (t.startsWith("nequi")) return "Nequi";
        if (t.startsWith("daviplata")) return "DaviPlata";
        if (t.startsWith("bancolombia")) return "Bancolombia";
        switch (r) {
            case "890806": return "Nequi";
            case "85888": return "DaviPlata";
            case "85540": case "85784": return "Bancolombia";
        }
        return null;
    }

    /** 72.068,29 | 8,000.00 | 9,250 | 23.020,00 -> centavos. Devuelve -1 si no es un numero. */
    static long monto(String s) {
        s = s.replaceAll("[^\\d.,]", "").replaceAll("[.,]+$", "");
        int i = Math.max(s.lastIndexOf('.'), s.lastIndexOf(','));
        String entero = s, dec = "00";
        if (i >= 0 && s.length() - i - 1 <= 2) { entero = s.substring(0, i); dec = (s.substring(i + 1) + "0").substring(0, 2); }
        entero = entero.replaceAll("\\D", "");
        if (entero.isEmpty() || entero.length() > 12) return -1;
        return Long.parseLong(entero) * 100 + Long.parseLong(dec);
    }

    static Mov leer(String remitente, String original) {
        String banco = banco(remitente, original);
        return banco == null ? null : leerDe(banco, original);
    }

    /** Para mensajes cuyo banco ya se conoce, como las notificaciones de su propia app. */
    static Mov leerDe(String banco, String original) {
        String texto = plano(original), t = texto.toLowerCase(Locale.ROOT);
        Mov m = new Mov();
        m.banco = banco;
        Matcher x = RECHAZO.matcher(t);
        String num;
        if (x.find()) { m.tipo = RECHAZADO; num = x.group(1); }
        else {
            boolean hay = false;
            for (Pattern v : VERBOS) { x = v.matcher(t); if (x.find()) { hay = true; break; } }
            if (!hay) return null;
            num = x.group(3);
            switch (x.group(1)) {
                case "recibiste": case "te envio": case "te enviaron": case "te transfirio": case "te transfirieron":
                case "te llego": case "te llegaron": case "te consignaron": case "te paso": case "te pasaron": m.tipo = INGRESO; break;
                case "transferiste": case "enviaste": m.tipo = TRANSFERENCIA; break;
                case "retiraste": case "sacaste": m.tipo = RETIRO; break;
                default: m.tipo = GASTO;
            }
        }
        m.centavos = monto(num);
        if (m.centavos <= 0) return null;
        String restoMin = t.substring(x.end()), resto = texto.substring(x.end());
        if (m.tipo == INGRESO || m.tipo == TRANSFERENCIA) {
            // El nombre puede venir antes del monto: "recibiste una transferencia de ANA por $..."
            Matcher antes = (m.tipo == INGRESO ? DE_ANTES : A_ANTES).matcher(x.group(2));
            if (antes.find()) m.comercio = limpiar(texto.substring(x.start(2) + antes.start(1), x.start(2) + antes.end(1)));
            // "JUAN PEREZ te envio $..."
            if (m.comercio == null && (x.group(1).equals("te envio") || x.group(1).equals("te transfirio") || x.group(1).equals("te paso"))) {
                String quien = limpiar(texto.substring(0, x.start()).replaceFirst("(?s)^.*[.:!,]", ""));
                if (!quien.isEmpty()) m.comercio = quien;
            }
            int punto = restoMin.indexOf(". ");
            if (punto >= 0) { restoMin = restoMin.substring(0, punto); resto = resto.substring(0, punto); }
        }
        Matcher c = (m.tipo == TRANSFERENCIA ? DESTINO : m.tipo == INGRESO ? ORIGEN : EN).matcher(restoMin);
        if (m.comercio == null && c.find()) m.comercio = limpiar(resto.substring(c.start(1), c.end(1)));
        if (m.comercio == null || m.comercio.isEmpty())
            m.comercio = m.tipo == INGRESO ? "Dinero recibido" : m.tipo == TRANSFERENCIA ? "Transferencia"
                    : m.tipo == RETIRO ? "Retiro" : "Compra con " + banco;
        return m;
    }

    static String limpiar(String s) {
        Matcher cta = Pattern.compile("(?i)^la cuenta \\*?\\d*?(\\d{4})$").matcher(s.trim());
        if (cta.find()) return "Cuenta *" + cta.group(1);
        s = s.replaceFirst("(?i)^(payu|dlo|ebanx|paypal|mercadopago|mercado pago|bold)\\s*\\*\\s*", "");
        s = s.replace('*', ' ').replaceAll("\\s+", " ").trim();
        return s.length() > 40 ? s.substring(0, 40).trim() : s;
    }

    /** Mensaje de banco con plata adentro que no supimos leer (no codigos de seguridad). */
    static boolean pareceMovimiento(String remitente, String original) {
        return banco(remitente, original) != null && tienePlata(original);
    }

    static boolean tienePlata(String original) {
        return original.contains("$")
                && !plano(original).toLowerCase(Locale.ROOT).matches(".*\\b(codigo|clave)\\b.*");
    }

    static final String[] CATEGORIAS = {"Mercado", "Comida", "Transporte", "Suscripciones", "Servicios", "Salud", "Compras", "Transferencias", "Otros"};
    private static final String[][] CLAVES = {
            {"Mercado", "ara", "d1", "exito", "olimpica", "carulla", "jumbo", "metro", "isimo", "makro", "surtimax", "supermercado", "surtimayorista"},
            {"Suscripciones", "netflix", "spotify", "claude", "anthropic", "openai", "chatgpt", "disney", "hbo", "max", "youtube", "icloud", "crunchyroll", "xbox", "playstation", "google one", "prime video", "canva"},
            {"Comida", "rappi", "restaurante", "mcdonald", "burger", "frisby", "kfc", "pizza", "cafe", "panaderia", "juan valdez", "tostao"},
            {"Transporte", "uber", "didi", "indrive", "cabify", "terpel", "primax", "texaco", "biomax", "transmilenio", "peaje", "parqueadero"},
            {"Servicios", "claro", "movistar", "tigo", "wom", "etb", "epm", "enel", "vanti", "acueducto", "gases", "afinia", "air-e"},
            {"Salud", "drogueria", "farmacia", "farmatodo", "cruz verde", "eps", "clinica"},
            {"Compras", "falabella", "mercado libre", "mercadolibre", "amazon", "homecenter", "alkosto", "ktronix", "temu", "shein", "zara"}};

    static String categoria(String comercio, int tipo) {
        if (tipo == INGRESO) return "Ingreso";
        if (tipo == TRANSFERENCIA) return "Transferencias";
        String c = " " + plano(comercio).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]", " ") + " ";
        for (String[] g : CLAVES) for (int i = 1; i < g.length; i++) if (c.contains(" " + g[i] + " ")) return g[0];
        return "Otros";
    }
}
