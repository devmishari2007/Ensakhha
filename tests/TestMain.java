import com.defha.ensakhha.TextTools;
import java.util.List;

/** JVM tests for the pure text logic. Run via tests/run.sh. */
public class TestMain {
    static int passed = 0, failed = 0;

    static void check(String name, boolean ok, String detail) {
        if (ok) { passed++; System.out.println("PASS " + name); }
        else { failed++; System.out.println("FAIL " + name + " :: " + detail); }
    }

    static void eq(String name, Object actual, Object expected) {
        check(name, expected == null ? actual == null : expected.equals(actual),
                "expected=[" + expected + "] actual=[" + actual + "]");
    }

    public static void main(String[] args) {
        // cleanExtraLines
        eq("clean trims and collapses", TextTools.cleanExtraLines("  أهلا  \n\n\n\nبالعالم \n"), "أهلا\n\nبالعالم");
        eq("clean keeps single breaks", TextTools.cleanExtraLines("سطر\nسطر"), "سطر\nسطر");
        eq("clean empty", TextTools.cleanExtraLines("  \n \n"), "");
        eq("clean null", TextTools.cleanExtraLines(null), "");
        eq("clean crlf", TextTools.cleanExtraLines("a\r\nb"), "a\nb");

        // mergeLines
        eq("merge joins wrapped", TextTools.mergeLines("هذا سطر\nمكسور هنا\n\nفقرة ثانية\nتكملتها"),
                "هذا سطر مكسور هنا\n\nفقرة ثانية تكملتها");
        eq("merge empty", TextTools.mergeLines(""), "");

        // links
        List<String> links = TextTools.extractLinks("زر https://example.com/page. ثم www.test.org/x، وكرر https://example.com/page.");
        eq("links count dedupe", links.size(), 2);
        eq("links first trimmed", links.get(0), "https://example.com/page");
        eq("links none", TextTools.extractLinks("لا روابط هنا").size(), 0);

        // emails / phones / numbers
        eq("email", TextTools.extractEmails("راسلني a.b+x@mail.co.uk اليوم").get(0), "a.b+x@mail.co.uk");
        List<String> phones = TextTools.extractPhones("اتصل +967 777 123 456 أو 0123456");
        check("phone found", phones.size() >= 1 && phones.get(0).contains("777"), phones.toString());
        eq("numbers", TextTools.joinLines(TextTools.extractNumbers("السعر 250 وخصم 10% وعدد ٣")),
                "250\n10%\n٣");

        // sensitive filter
        check("otp pure code", TextTools.isSensitive("483920"), "");
        check("otp spaced code", TextTools.isSensitive("483 920"), "");
        check("otp sentence", TextTools.isSensitive("رمز التحقق الخاص بك هو 483920"), "");
        check("password mention", TextTools.isSensitive("your password is hunter2x9"), "");
        check("card luhn", TextTools.isSensitive("4242 4242 4242 4242"), "");
        check("password-like token", TextTools.isSensitive("P@ssw0rd99"), "");
        check("normal arabic not sensitive", !TextTools.isSensitive("اجتماعنا غدا الساعة الخامسة"), "");
        check("phone not sensitive", !TextTools.isSensitive("+967777123456"), "");
        check("long number not card", !TextTools.isSensitive("1234567890123"), "");
        check("empty not sensitive", !TextTools.isSensitive(""), "");
        // A bare 4-digit number is treated as a code (conservative trade-off).
        check("bare 4 digits treated as code", TextTools.isSensitive("2026"), "");

        // dedupe
        eq("dedupe normalize", TextTools.dedupeKey("  Hello   World \n"), "hello world");
        eq("dedupe null", TextTools.dedupeKey(null), "");

        // arabic detection
        check("arabic yes", TextTools.containsArabic("hello مرحبا"), "");
        check("arabic no", !TextTools.containsArabic("hello 123"), "");

        // crop mapping: view 1000x1000, bitmap 500x1000 -> scale 1, offX 250
        int[] r = TextTools.mapSelectionToBitmap(250, 0, 750, 1000, 1000, 1000, 500, 1000);
        check("crop full", r != null && r[0] == 0 && r[1] == 0 && r[2] == 500 && r[3] == 1000,
                r == null ? "null" : java.util.Arrays.toString(r));
        int[] r2 = TextTools.mapSelectionToBitmap(750, 1000, 250, 0, 1000, 1000, 500, 1000);
        check("crop reversed drag", r2 != null && r2[0] == 0 && r2[2] == 500, "");
        int[] r3 = TextTools.mapSelectionToBitmap(0, 0, 1000, 500, 1000, 500, 2000, 1000);
        check("crop scaled", r3 != null && r3[0] == 0 && r3[1] == 0 && r3[2] == 2000 && r3[3] == 1000,
                r3 == null ? "null" : java.util.Arrays.toString(r3));
        check("crop tiny rejected", TextTools.mapSelectionToBitmap(100, 100, 104, 104, 1000, 1000, 500, 500) == null, "");
        check("crop clamp", TextTools.mapSelectionToBitmap(-500, -500, 2000, 2000, 1000, 1000, 500, 500) != null, "");
        check("crop bad dims", TextTools.mapSelectionToBitmap(0, 0, 10, 10, 0, 0, 5, 5) == null, "");

        // black frame
        check("black frame", TextTools.isMostlyBlack(new int[]{0xFF000000, 0xFF010101, 0xFF000000}), "");
        check("not black", !TextTools.isMostlyBlack(new int[]{0xFFFFFFFF, 0xFF000000}), "");
        check("black empty", TextTools.isMostlyBlack(new int[0]), "");


        // ---- LensLogic: filtering ----
        java.util.List<com.defha.ensakhha.LensLogic.Word> raw = new java.util.ArrayList<>();
        raw.add(w("مرحبا", 800, 100, 950, 140, 90));
        raw.add(w("بالعالم", 600, 100, 790, 140, 88));
        raw.add(w("777123456", 600, 200, 800, 235, 25)); // lone number, low conf: keep
        raw.add(w("x", 100, 300, 115, 330, 30));          // 1-letter fragment low conf: drop
        raw.add(w("|||", 100, 400, 160, 430, 95));        // punctuation only: drop
        raw.add(w("garbage", 100, 500, 300, 535, 10));    // very low conf: drop
        raw.add(w("", 0, 0, 50, 50, 99));                 // empty: drop
        java.util.List<com.defha.ensakhha.LensLogic.Word> filtered =
                com.defha.ensakhha.LensLogic.filterWords(raw);
        eq("filter keeps arabic+number", filtered.size(), 3);

        // ---- LensLogic: grouping + RTL order ----
        java.util.List<com.defha.ensakhha.LensLogic.Line> lines =
                com.defha.ensakhha.LensLogic.groupIntoLines(filtered);
        eq("lines count", lines.size(), 2);
        eq("arabic line RTL order", lines.get(0).text, "مرحبا بالعالم");
        eq("number line kept", lines.get(1).text, "777123456");
        eq("linesToText", com.defha.ensakhha.LensLogic.linesToText(lines),
                "مرحبا بالعالم\n777123456");
        eq("selectedText", com.defha.ensakhha.LensLogic.selectedText(
                lines, new boolean[]{false, true}), "777123456");

        // English line LTR order
        java.util.List<com.defha.ensakhha.LensLogic.Word> en = new java.util.ArrayList<>();
        en.add(w("world", 300, 100, 450, 140, 92));
        en.add(w("Hello", 100, 100, 290, 140, 95));
        eq("english line LTR", com.defha.ensakhha.LensLogic
                .groupIntoLines(en).get(0).text, "Hello world");

        // Side-by-side lines: Arabic row reads right first
        java.util.List<com.defha.ensakhha.LensLogic.Word> row = new java.util.ArrayList<>();
        row.add(w("يسار", 50, 100, 200, 140, 90));
        row.add(w("يمين", 700, 100, 900, 140, 90));
        // (same cluster row merges into one RTL line)
        eq("same row RTL merge", com.defha.ensakhha.LensLogic
                .groupIntoLines(row).get(0).text, "يمين يسار");

        // ---- LensLogic: merge passes ----
        java.util.List<com.defha.ensakhha.LensLogic.Word> pass1 = new java.util.ArrayList<>();
        pass1.add(w("السعر", 700, 100, 850, 140, 85));
        pass1.add(w("25O", 500, 100, 620, 140, 60)); // misread zero as O
        java.util.List<com.defha.ensakhha.LensLogic.Word> pass2 = new java.util.ArrayList<>();
        pass2.add(w("السعر", 702, 101, 852, 141, 80)); // duplicate, lower conf
        pass2.add(w("250", 502, 100, 622, 140, 78));    // correct digits, higher conf
        pass2.add(w("ريال", 350, 100, 480, 140, 82));   // only in pass2: recovered
        java.util.List<java.util.List<com.defha.ensakhha.LensLogic.Word>> passes =
                new java.util.ArrayList<>();
        passes.add(pass1);
        passes.add(pass2);
        java.util.List<com.defha.ensakhha.LensLogic.Line> merged =
                com.defha.ensakhha.LensLogic.linesFromPasses(passes);
        eq("merge dedupes and recovers", merged.size(), 1);
        eq("merge picks better reading", merged.get(0).text, "السعر 250 ريال");

        // Number missed by pass1 entirely, found by sparse pass2
        java.util.List<com.defha.ensakhha.LensLogic.Word> pA = new java.util.ArrayList<>();
        pA.add(w("اتصل", 700, 100, 820, 140, 88));
        java.util.List<com.defha.ensakhha.LensLogic.Word> pB = new java.util.ArrayList<>();
        pB.add(w("777123456", 400, 300, 650, 340, 40));
        java.util.List<java.util.List<com.defha.ensakhha.LensLogic.Word>> passes2 =
                new java.util.ArrayList<>();
        passes2.add(pA);
        passes2.add(pB);
        eq("missed number recovered", com.defha.ensakhha.LensLogic
                .linesFromPasses(passes2).size(), 2);

        // ---- LensLogic: safe corrections ----
        eq("fix digit lookalikes", com.defha.ensakhha.LensLogic.fixWord("25O"), "250");
        eq("fix phone lookalikes", com.defha.ensakhha.LensLogic.fixWord("777l23456"), "777123456");
        eq("fix letter intruder", com.defha.ensakhha.LensLogic.fixWord("He11o"), "Hello");
        eq("arabic untouched", com.defha.ensakhha.LensLogic.fixWord("مدرسة"), "مدرسة");
        eq("english word untouched", com.defha.ensakhha.LensLogic.fixWord("Google"), "Google");
        check("mean confidence", com.defha.ensakhha.LensLogic
                .meanConfidence(lines) > 0, "");

        // ---- PackLogic: pair dirs ----
        eq("pair ar", com.defha.ensakhha.PackLogic.pairDirName("ar"), "ar_en");
        eq("pair fr", com.defha.ensakhha.PackLogic.pairDirName("fr"), "en_fr");
        eq("pair he legacy", com.defha.ensakhha.PackLogic.pairDirName("he"), "en_iw");
        check("pair en null", com.defha.ensakhha.PackLogic.pairDirName("en") == null, "");

        // ---- PackLogic: progress math ----
        eq("percent real", com.defha.ensakhha.PackLogic.percent(15_000_000, 30_000_000), 50);
        eq("percent estimate capped", com.defha.ensakhha.PackLogic
                .percent(90_000_000, -1), 99);
        eq("percent zero", com.defha.ensakhha.PackLogic.percent(0, 100), 0);
        eq("remaining real", com.defha.ensakhha.PackLogic.remaining(10, 30), 20L);
        check("mb arabic digits", com.defha.ensakhha.PackLogic
                .mb(30L * 1024 * 1024).equals("٣٠٫٠"),
                com.defha.ensakhha.PackLogic.mb(30L * 1024 * 1024));

        // ---- PackLogic: manifest round-trip + validation ----
        String sha = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        java.util.List<com.defha.ensakhha.PackLogic.FileEntry> entries =
                new java.util.ArrayList<>();
        entries.add(new com.defha.ensakhha.PackLogic.FileEntry(
                "ar", "models/ar_en/25/merged_dict_ar_en_both.bin", 12345678L, sha));
        entries.add(new com.defha.ensakhha.PackLogic.FileEntry(
                "tr", "models/en_tr/25/merged_dict_en_tr_both.bin", 23456789L, sha));
        String manifestText = com.defha.ensakhha.PackLogic
                .buildManifest("1.1", entries);
        com.defha.ensakhha.PackLogic.Manifest parsed =
                com.defha.ensakhha.PackLogic.parseManifest(manifestText);
        eq("manifest langs", parsed.languages.size(), 2);
        eq("manifest files", parsed.files.size(), 2);
        eq("manifest total", parsed.totalBytes(), 12345678L + 23456789L);
        eq("manifest app", parsed.appVersion, "1.1");
        check("manifest bad header rejected", throwsParse("hello\nlang=ar\n"), "");
        check("manifest traversal rejected", throwsParse(
                "ENSAKHHA-PACKS 1\nlang=ar\nfile=models/../evil|10|" + sha + "\n"), "");
        check("manifest bad hash rejected", throwsParse(
                "ENSAKHHA-PACKS 1\nlang=ar\nfile=models/ar_en/x.bin|10|zzzz\n"), "");
        check("manifest lang without files rejected", throwsParse(
                "ENSAKHHA-PACKS 1\nlang=ar\nlang=tr\nfile=models/ar_en/x.bin|10|"
                        + sha + "\n"), "");
        check("safe path ok", com.defha.ensakhha.PackLogic
                .isSafeEntryPath("models/ar_en/25/x.bin"), "");
        check("safe path abs rejected", !com.defha.ensakhha.PackLogic
                .isSafeEntryPath("/etc/passwd"), "");


        // ---- TranslateLogic: route choice ----
        com.defha.ensakhha.TranslateLogic.Route R;
        R = com.defha.ensakhha.TranslateLogic.decideRoute("ar", "en", true, false, false);
        eq("route offline both packs (en pivot)", R,
                com.defha.ensakhha.TranslateLogic.Route.OFFLINE);
        R = com.defha.ensakhha.TranslateLogic.decideRoute("ar", "tr", true, false, true);
        eq("route online offer", R,
                com.defha.ensakhha.TranslateLogic.Route.ONLINE_OFFER);
        R = com.defha.ensakhha.TranslateLogic.decideRoute("ar", "tr", true, false, false);
        eq("route no pack no net", R,
                com.defha.ensakhha.TranslateLogic.Route.NO_PACK_NO_NET);
        R = com.defha.ensakhha.TranslateLogic.decideRoute("en", "ar", false, true, false);
        eq("route english needs no pack", R,
                com.defha.ensakhha.TranslateLogic.Route.OFFLINE);
        R = com.defha.ensakhha.TranslateLogic.decideRoute("ar", "ar", false, false, true);
        eq("route same language", R,
                com.defha.ensakhha.TranslateLogic.Route.SAME_LANGUAGE);
        eq("missing packs", com.defha.ensakhha.TranslateLogic
                .missingPacks("tr", "fr", false, false).size(), 2);
        eq("missing packs en exempt", com.defha.ensakhha.TranslateLogic
                .missingPacks("en", "fr", false, true).size(), 0);

        // ---- TranslateLogic: swap ----
        String[] sw = com.defha.ensakhha.TranslateLogic
                .swapped("en", "ar", "hello", "مرحبا");
        eq("swap src", sw[0], "ar");
        eq("swap dst", sw[1], "en");
        eq("swap srcText", sw[2], "مرحبا");
        eq("swap dstText", sw[3], "hello");

        // ---- TranslateLogic: script suggestion ----
        eq("detect arabic", com.defha.ensakhha.TranslateLogic
                .detectScriptLanguage("الطقس جميل اليوم"), "ar");
        eq("detect latin", com.defha.ensakhha.TranslateLogic
                .detectScriptLanguage("The weather is beautiful"), "en");
        eq("detect cyrillic", com.defha.ensakhha.TranslateLogic
                .detectScriptLanguage("Погода сегодня хорошая"), "ru");
        check("detect too short null", com.defha.ensakhha.TranslateLogic
                .detectScriptLanguage("ab") == null, "");
        String[] sug = com.defha.ensakhha.TranslateLogic
                .suggestPair("الطقس جميل اليوم", "en", "ar");
        check("suggest arabic to english", sug != null
                && sug[0].equals("ar") && sug[1].equals("en"),
                java.util.Arrays.toString(sug));
        check("no suggestion when pair fits", com.defha.ensakhha.TranslateLogic
                .suggestPair("الطقس جميل اليوم", "ar", "en") == null, "");
        check("no nag for persian source", com.defha.ensakhha.TranslateLogic
                .suggestPair("الطقس جميل اليوم", "fa", "en") == null, "");
        String[] sug2 = com.defha.ensakhha.TranslateLogic
                .suggestPair("The weather is beautiful today", "ar", "tr");
        check("suggest english keep target", sug2 != null
                && sug2[0].equals("en") && sug2[1].equals("tr"),
                java.util.Arrays.toString(sug2));

        // ---- TranslateLogic: splitting ----
        StringBuilder longAr = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            longAr.append("هذا سطر عربي طويل للاختبار رقم ").append(i).append(". ");
        }
        java.util.List<com.defha.ensakhha.TranslateLogic.Chunk> chunks =
                com.defha.ensakhha.TranslateLogic.splitForOnline(
                        longAr.toString(), 450);
        boolean allFit = true;
        StringBuilder rejoined = new StringBuilder();
        for (com.defha.ensakhha.TranslateLogic.Chunk c : chunks) {
            if (com.defha.ensakhha.TranslateLogic.utf8Bytes(c.text) > 450) allFit = false;
            rejoined.append(c.text).append(c.sepAfter);
        }
        check("chunks fit byte limit", allFit && chunks.size() > 1,
                "chunks=" + chunks.size());
        eq("chunks rejoin", rejoined.toString(), longAr.toString());
        java.util.List<com.defha.ensakhha.TranslateLogic.Chunk> paras =
                com.defha.ensakhha.TranslateLogic.splitForOnline(
                        "فقرة أولى هنا\n\nفقرة ثانية هنا", 450);
        StringBuilder paraJoin = new StringBuilder();
        for (com.defha.ensakhha.TranslateLogic.Chunk c : paras) {
            paraJoin.append(c.text).append(c.sepAfter);
        }
        eq("paragraphs preserved", paraJoin.toString(),
                "فقرة أولى هنا\n\nفقرة ثانية هنا");
        String hugeWord = new String(new char[600]).replace('\0', 'a');
        java.util.List<com.defha.ensakhha.TranslateLogic.Chunk> hard =
                com.defha.ensakhha.TranslateLogic.splitForOnline(hugeWord, 450);
        check("huge word hard split", hard.size() == 2
                && com.defha.ensakhha.TranslateLogic.utf8Bytes(hard.get(0).text) <= 450,
                "parts=" + hard.size());
        eq("split empty", com.defha.ensakhha.TranslateLogic
                .splitForOnline("  ", 450).size(), 0);

        // ---- TranslateLogic: MyMemory parsing (saved samples) ----
        // Real shape captured 2026-12-22: responseData picked a bad
        // quality-0 match; a quality-74 match is the right answer.
        String badPick = "{\"responseData\":{\"translatedText\":\"No, it's okay.\","
                + "\"match\":0.99},\"quotaFinished\":false,\"responseStatus\":200,"
                + "\"matches\":[{\"segment\":\"الطقس جميل اليوم.\","
                + "\"translation\":\"No, it's okay.\",\"source\":\"ar-SA\","
                + "\"target\":\"en-GB\",\"quality\":\"0\",\"match\":0.99},"
                + "{\"segment\":\"الطقس جميل اليوم\","
                + "\"translation\":\"The weather's nice today.\","
                + "\"source\":\"ar-SA\",\"target\":\"en-US\","
                + "\"quality\":\"74\",\"match\":0.98}]}";
        com.defha.ensakhha.TranslateLogic.Parsed mm =
                com.defha.ensakhha.TranslateLogic.parseMyMemory(
                        badPick, "الطقس جميل اليوم", "en");
        check("parse picks quality match", mm.ok
                && mm.text.contains("weather"), String.valueOf(mm.text));

        // Wrong-script TM entry must lose to the Arabic-script one.
        String wrongScript = "{\"responseData\":{\"translatedText\":\"Ciao Mondo!\","
                + "\"match\":1},\"quotaFinished\":false,\"responseStatus\":200,"
                + "\"matches\":[{\"segment\":\"Hello World!\","
                + "\"translation\":\"Ciao Mondo!\",\"target\":\"ar-SA\","
                + "\"quality\":74,\"match\":1},"
                + "{\"segment\":\"Hello World!\","
                + "\"translation\":\"\\u0645\\u0631\\u062d\\u0628\\u0627 "
                + "\\u0627\\u0644\\u0639\\u0627\\u0644\\u0645!\","
                + "\"target\":\"ar-SA\",\"quality\":74,\"match\":0.99}]}";
        mm = com.defha.ensakhha.TranslateLogic.parseMyMemory(
                wrongScript, "Hello World!", "ar");
        check("parse rejects wrong script", mm.ok
                && mm.text.contains("مرحبا"), String.valueOf(mm.text));

        String quota = "{\"responseData\":{\"translatedText\":"
                + "\"YOU USED ALL AVAILABLE FREE TRANSLATIONS FOR TODAY\"},"
                + "\"quotaFinished\":true,\"responseStatus\":200,\"matches\":[]}";
        mm = com.defha.ensakhha.TranslateLogic.parseMyMemory(quota, "hi", "ar");
        check("parse quota", !mm.ok && "QUOTA".equals(mm.errorKind),
                String.valueOf(mm.errorKind));

        String invalid = "{\"responseData\":{\"translatedText\":\"INVALID LANGUAGE PAIR\"},"
                + "\"quotaFinished\":false,\"responseStatus\":403,\"matches\":[]}";
        mm = com.defha.ensakhha.TranslateLogic.parseMyMemory(invalid, "hi", "xx");
        check("parse invalid", !mm.ok && "INVALID".equals(mm.errorKind),
                String.valueOf(mm.errorKind));

        mm = com.defha.ensakhha.TranslateLogic.parseMyMemory("", "hi", "ar");
        check("parse empty body", !mm.ok && "SERVICE".equals(mm.errorKind), "");

        String plain = "{\"responseData\":{\"translatedText\":\"مرحبا\",\"match\":0.9},"
                + "\"quotaFinished\":false,\"responseStatus\":200,\"matches\":[]}";
        mm = com.defha.ensakhha.TranslateLogic.parseMyMemory(plain, "hello", "ar");
        check("parse responseData fallback", mm.ok
                && mm.text.equals("مرحبا"), String.valueOf(mm.text));

        eq("mymemory lang zh", com.defha.ensakhha.TranslateLogic
                .myMemoryLang("zh"), "zh-CN");
        eq("mymemory lang ar", com.defha.ensakhha.TranslateLogic
                .myMemoryLang("ar"), "ar");

        System.out.println("TOTAL passed=" + passed + " failed=" + failed);
        if (failed > 0) System.exit(1);
    }

    static com.defha.ensakhha.LensLogic.Word w(String t, int l, int top,
                                               int r, int b, float conf) {
        return new com.defha.ensakhha.LensLogic.Word(t, l, top, r, b, conf);
    }

    static boolean throwsParse(String text) {
        try {
            com.defha.ensakhha.PackLogic.parseManifest(text);
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }
}
