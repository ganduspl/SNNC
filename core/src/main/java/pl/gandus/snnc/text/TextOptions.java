package pl.gandus.snnc.text;
import java.util.Locale;
final class TextOptions {
    private TextOptions() {}
    static String content(String s) {
        String text = s.replace("\\n", "\n");
        if (text.isBlank() || text.length() > 512 || text.chars().filter(c -> c == '\n').count() >= 8)
            throw new IllegalArgumentException("Napis musi mieć 1–512 znaków i maksymalnie 8 linii.");
        return text;
    }
    static boolean background(String s) {
        return switch (s.toLowerCase(Locale.ROOT)) {
            case "tlo", "tło" -> true;
            case "bez" -> false;
            default -> throw new IllegalArgumentException("Tło: tlo lub bez.");
        };
    }
    static String billboard(String s) {
        return switch (s.toLowerCase(Locale.ROOT)) {
            case "fixed", "staly", "stały" -> "FIXED";
            case "vertical", "pion" -> "VERTICAL";
            case "center", "gracz" -> "CENTER";
            default -> throw new IllegalArgumentException("Tryby: fixed, vertical, center.");
        };
    }
    static float scale(String s) {
        float value;
        try { value = Float.parseFloat(s.replace(',', '.')); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("Rozmiar: liczba od 0.1 do 5."); }
        if (!Float.isFinite(value) || value < .1f || value > 5f)
            throw new IllegalArgumentException("Rozmiar: liczba od 0.1 do 5.");
        return value;
    }
}
