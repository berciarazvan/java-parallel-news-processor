import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

public class Tema1 {
    static class Article {
        String uuid;
        String title;
        String author;
        String url;
        String text;
        String published;
        String language;
        List<String> categories;

        Article(String uuid, String title, String author, String url,
                String text, String published, String language, List<String> categories) {
            this.uuid = uuid;
            this.title = title;
            this.author = author;
            this.url = url;
            this.text = text;
            this.published = published;
            this.language = language;
            this.categories = categories;
        }
    }

    static class AuxFiles {
        List<String> languages;
        List<String> categories;
        Set<String> linkingWords;

        AuxFiles(List<String> languages, List<String> categories, Set<String> linkingWords) {
            this.languages = languages;
            this.categories = categories;
            this.linkingWords = linkingWords;
        }
    }

    static class Worker extends Thread {
        private final LinkedList<String> queue;
        private final List<Article> articles;
        private final ConcurrentHashMap<String, Integer> uuidCount;
        private final ConcurrentHashMap<String, Integer> titleCount;
        private final ObjectMapper mapper;

        Worker(LinkedList<String> queue,
               List<Article> articles,
               ConcurrentHashMap<String, Integer> uuidCount,
               ConcurrentHashMap<String, Integer> titleCount,
               ObjectMapper mapper) {
            this.queue = queue;
            this.articles = articles;
            this.uuidCount = uuidCount;
            this.titleCount = titleCount;
            this.mapper = mapper;
        }

        @Override
        public void run() {
            while (true) {
                String path;
                synchronized (queue) {
                    if (queue.isEmpty()) {
                        break;
                    }
                    path = queue.removeFirst();
                }
                processFile(path);
            }
        }

        private void processFile(String path) {
            try {
                JsonNode root = mapper.readTree(new File(path));
                if (!root.isArray()) {
                    return;
                }
                for (JsonNode node : root) {
                    String uuid = getText(node, "uuid");
                    String title = getText(node, "title");
                    String author = getText(node, "author");
                    String url = getText(node, "url");
                    String text = getText(node, "text");
                    String published = getText(node, "published");
                    String language = getText(node, "language").trim();
                    List<String> cats = new ArrayList<>();
                    JsonNode cnode = node.get("categories");
                    if (cnode != null && cnode.isArray()) {
                        for (JsonNode cn : cnode) {
                            String v = cn.asText();
                            if (v != null) {
                                v = v.trim();
                                if (!v.isEmpty()) {
                                    cats.add(v);
                                }
                            }
                        }
                    }
                    Article a = new Article(uuid, title, author, url, text, published, language, cats);
                    articles.add(a);
                    if (!uuid.isEmpty()) {
                        uuidCount.merge(uuid, 1, Integer::sum);
                    }
                    if (!title.isEmpty()) {
                        titleCount.merge(title, 1, Integer::sum);
                    }
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }

        private String getText(JsonNode node, String field) {
            JsonNode n = node.get(field);
            if (n == null || n.isNull()) {
                return "";
            }
            String s = n.asText();
            if (s == null) {
                return "";
            }
            return s;
        }
    }

    public static void main(String[] args) throws Exception {
        int numThreads = Integer.parseInt(args[0]);
        String articlesListFile = args[1];
        String auxFile = args[2];

        List<String> articleFiles = readArticleFiles(articlesListFile);
        AuxFiles aux = readAuxFiles(auxFile);

        LinkedList<String> queue = new LinkedList<>(articleFiles);
        List<Article> allArticles = Collections.synchronizedList(new ArrayList<>());
        ConcurrentHashMap<String, Integer> uuidCount = new ConcurrentHashMap<>();
        ConcurrentHashMap<String, Integer> titleCount = new ConcurrentHashMap<>();
        ObjectMapper mapper = new ObjectMapper();

        List<Worker> workers = new ArrayList<>();
        for (int i = 0; i < numThreads; i++) {
            Worker w = new Worker(queue, allArticles, uuidCount, titleCount, mapper);
            workers.add(w);
            w.start();
        }
        for (Worker w : workers) {
            w.join();
        }

        List<Article> uniqueArticles = new ArrayList<>();
        int duplicatesFound = 0;
        for (Article a : allArticles) {
            int cu = uuidCount.getOrDefault(a.uuid, 0);
            int ct = titleCount.getOrDefault(a.title, 0);
            if (cu == 1 && ct == 1) {
                uniqueArticles.add(a);
            } else {
                duplicatesFound++;
            }
        }

        Map<String, Integer> authorCount = new HashMap<>();
        Map<String, Integer> languageCount = new HashMap<>();
        for (Article a : uniqueArticles) {
            String author = a.author == null ? "" : a.author;
            authorCount.put(author, authorCount.getOrDefault(author, 0) + 1);
            String lang = a.language == null ? "" : a.language;
            languageCount.put(lang, languageCount.getOrDefault(lang, 0) + 1);
        }

        Article mostRecent = null;
        for (Article a : uniqueArticles) {
            if (mostRecent == null) {
                mostRecent = a;
            } else {
                int cmp = a.published.compareTo(mostRecent.published);
                if (cmp > 0) {
                    mostRecent = a;
                } else if (cmp == 0) {
                    if (a.uuid.compareTo(mostRecent.uuid) < 0) {
                        mostRecent = a;
                    }
                }
            }
        }

        Map<String, String> categoryToNormalized = new HashMap<>();
        for (String c : aux.categories) {
            categoryToNormalized.put(c, normalizeCategory(c));
        }

        Map<String, Set<String>> categoryToUuids = new HashMap<>();
        for (String c : aux.categories) {
            categoryToUuids.put(c, new TreeSet<>());
        }
        Map<String, Set<String>> languageToUuids = new HashMap<>();
        for (String l : aux.languages) {
            languageToUuids.put(l, new TreeSet<>());
        }

        for (Article a : uniqueArticles) {
            for (String c : a.categories) {
                Set<String> s = categoryToUuids.get(c);
                if (s != null) {
                    s.add(a.uuid);
                }
            }
            Set<String> sl = languageToUuids.get(a.language);
            if (sl != null) {
                sl.add(a.uuid);
            }
        }

        writeAllArticles(uniqueArticles);
        writeCategoryFiles(categoryToUuids, categoryToNormalized);
        writeLanguageFiles(languageToUuids);
        Map<String, Integer> keywordCount = computeKeywords(uniqueArticles, aux.linkingWords);
        writeKeywords(keywordCount);
        writeReports(duplicatesFound, uniqueArticles.size(), authorCount, languageCount,
                categoryToUuids, categoryToNormalized, mostRecent, keywordCount);
    }

    private static List<String> readArticleFiles(String path) throws IOException {
        List<String> files = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(path), StandardCharsets.UTF_8))) {
            String line = br.readLine();
            int n = Integer.parseInt(line.trim());
            for (int i = 0; i < n; i++) {
                String p = br.readLine();
                if (p != null) {
                    files.add(p.trim());
                }
            }
        }
        return files;
    }

    private static AuxFiles readAuxFiles(String path) throws IOException {
        String languagesPath;
        String categoriesPath;
        String linkingWordsPath;
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(path), StandardCharsets.UTF_8))) {
            String dummy = br.readLine();
            languagesPath = br.readLine().trim();
            categoriesPath = br.readLine().trim();
            linkingWordsPath = br.readLine().trim();
        }
        List<String> languages = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(languagesPath), StandardCharsets.UTF_8))) {
            String line = br.readLine();
            int n = Integer.parseInt(line.trim());
            for (int i = 0; i < n; i++) {
                String lang = br.readLine();
                if (lang != null) {
                    languages.add(lang.trim());
                }
            }
        }
        List<String> categories = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(categoriesPath), StandardCharsets.UTF_8))) {
            String line = br.readLine();
            int n = Integer.parseInt(line.trim());
            for (int i = 0; i < n; i++) {
                String cat = br.readLine();
                if (cat != null) {
                    categories.add(cat.trim());
                }
            }
        }
        Set<String> linkingWords = new HashSet<>();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(linkingWordsPath), StandardCharsets.UTF_8))) {
            String line = br.readLine();
            int n = Integer.parseInt(line.trim());
            for (int i = 0; i < n; i++) {
                String w = br.readLine();
                if (w != null) {
                    linkingWords.add(w.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        return new AuxFiles(languages, categories, linkingWords);
    }

    private static String normalizeCategory(String s) {
        String noCommas = s.replace(",", "");
        String trimmed = noCommas.trim();
        return trimmed.replaceAll("\\s+", "_");
    }

    private static void writeAllArticles(List<Article> articles) throws IOException {
        List<Article> list = new ArrayList<>(articles);
        list.sort(new Comparator<Article>() {
            @Override
            public int compare(Article a, Article b) {
                int cmp = b.published.compareTo(a.published);
                if (cmp != 0) {
                    return cmp;
                }
                return a.uuid.compareTo(b.uuid);
            }
        });
        try (BufferedWriter bw = new BufferedWriter(
                new OutputStreamWriter(new FileOutputStream("all_articles.txt"), StandardCharsets.UTF_8))) {
            for (Article a : list) {
                bw.write(a.uuid);
                bw.write(" ");
                bw.write(a.published);
                bw.newLine();
            }
        }
    }

    private static void writeCategoryFiles(Map<String, Set<String>> categoryToUuids,
                                           Map<String, String> categoryToNormalized) throws IOException {
        for (Map.Entry<String, Set<String>> e : categoryToUuids.entrySet()) {
            Set<String> uuids = e.getValue();
            if (uuids.isEmpty()) {
                continue;
            }
            String normalized = categoryToNormalized.get(e.getKey());
            String fileName = normalized + ".txt";
            try (BufferedWriter bw = new BufferedWriter(
                    new OutputStreamWriter(new FileOutputStream(fileName), StandardCharsets.UTF_8))) {
                for (String uuid : uuids) {
                    bw.write(uuid);
                    bw.newLine();
                }
            }
        }
    }

    private static void writeLanguageFiles(Map<String, Set<String>> languageToUuids) throws IOException {
        for (Map.Entry<String, Set<String>> e : languageToUuids.entrySet()) {
            Set<String> uuids = e.getValue();
            if (uuids.isEmpty()) {
                continue;
            }
            String fileName = e.getKey() + ".txt";
            try (BufferedWriter bw = new BufferedWriter(
                    new OutputStreamWriter(new FileOutputStream(fileName), StandardCharsets.UTF_8))) {
                for (String uuid : uuids) {
                    bw.write(uuid);
                    bw.newLine();
                }
            }
        }
    }

    private static Map<String, Integer> computeKeywords(List<Article> articles, Set<String> linkingWords) {
        Map<String, Integer> keywordCount = new HashMap<>();
        for (Article a : articles) {
            if (!"english".equals(a.language)) {
                continue;
            }
            if (a.text == null) {
                continue;
            }
            String lower = a.text.toLowerCase(Locale.ROOT);
            String[] tokens = lower.split("\\s+");
            Set<String> wordsInArticle = new HashSet<>();
            for (String t : tokens) {
                String w = normalizeWord(t);
                if (w.isEmpty()) {
                    continue;
                }
                if (linkingWords.contains(w)) {
                    continue;
                }
                wordsInArticle.add(w);
            }
            for (String w : wordsInArticle) {
                keywordCount.put(w, keywordCount.getOrDefault(w, 0) + 1);
            }
        }
        return keywordCount;
    }

    private static String normalizeWord(String t) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.isLetter(c)) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static void writeKeywords(Map<String, Integer> keywordCount) throws IOException {
        List<Map.Entry<String, Integer>> list = new ArrayList<>(keywordCount.entrySet());
        list.sort(new Comparator<Map.Entry<String, Integer>>() {
            @Override
            public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) {
                int cmp = Integer.compare(b.getValue(), a.getValue());
                if (cmp != 0) {
                    return cmp;
                }
                return a.getKey().compareTo(b.getKey());
            }
        });
        try (BufferedWriter bw = new BufferedWriter(
                new OutputStreamWriter(new FileOutputStream("keywords_count.txt"), StandardCharsets.UTF_8))) {
            for (Map.Entry<String, Integer> e : list) {
                bw.write(e.getKey());
                bw.write(" ");
                bw.write(Integer.toString(e.getValue()));
                bw.newLine();
            }
        }
    }

    private static void writeReports(int duplicatesFound,
                                     int uniqueArticles,
                                     Map<String, Integer> authorCount,
                                     Map<String, Integer> languageCount,
                                     Map<String, Set<String>> categoryToUuids,
                                     Map<String, String> categoryToNormalized,
                                     Article mostRecent,
                                     Map<String, Integer> keywordCount) throws IOException {
        String bestAuthor = "";
        int bestAuthorCount = 0;
        for (Map.Entry<String, Integer> e : authorCount.entrySet()) {
            String name = e.getKey();
            int count = e.getValue();
            if (count > bestAuthorCount) {
                bestAuthorCount = count;
                bestAuthor = name;
            } else if (count == bestAuthorCount && count != 0) {
                if (name.compareTo(bestAuthor) < 0) {
                    bestAuthor = name;
                }
            }
        }

        String topLanguage = "";
        int topLanguageCount = 0;
        for (Map.Entry<String, Integer> e : languageCount.entrySet()) {
            String lang = e.getKey();
            int count = e.getValue();
            if (count > topLanguageCount) {
                topLanguageCount = count;
                topLanguage = lang;
            } else if (count == topLanguageCount && count != 0) {
                if (lang.compareTo(topLanguage) < 0) {
                    topLanguage = lang;
                }
            }
        }

        String topCategoryNorm = "";
        int topCategoryCount = 0;
        for (Map.Entry<String, Set<String>> e : categoryToUuids.entrySet()) {
            int count = e.getValue().size();
            if (count == 0) {
                continue;
            }
            String norm = categoryToNormalized.get(e.getKey());
            if (count > topCategoryCount) {
                topCategoryCount = count;
                topCategoryNorm = norm;
            } else if (count == topCategoryCount) {
                if (norm.compareTo(topCategoryNorm) < 0) {
                    topCategoryNorm = norm;
                }
            }
        }

        String topKeyword = "";
        int topKeywordCount = 0;
        for (Map.Entry<String, Integer> e : keywordCount.entrySet()) {
            String w = e.getKey();
            int count = e.getValue();
            if (count > topKeywordCount) {
                topKeywordCount = count;
                topKeyword = w;
            } else if (count == topKeywordCount && count != 0) {
                if (w.compareTo(topKeyword) < 0) {
                    topKeyword = w;
                }
            }
        }

        try (BufferedWriter bw = new BufferedWriter(
                new OutputStreamWriter(new FileOutputStream("reports.txt"), StandardCharsets.UTF_8))) {
            bw.write("duplicates_found - " + duplicatesFound);
            bw.newLine();
            bw.write("unique_articles - " + uniqueArticles);
            bw.newLine();
            bw.write("best_author - " + bestAuthor + " " + bestAuthorCount);
            bw.newLine();
            bw.write("top_language - " + topLanguage + " " + topLanguageCount);
            bw.newLine();
            bw.write("top_category - " + topCategoryNorm + " " + topCategoryCount);
            bw.newLine();
            if (mostRecent != null) {
                bw.write("most_recent_article - " + mostRecent.published + " " + mostRecent.url);
            } else {
                bw.write("most_recent_article -  - ");
            }
            bw.newLine();
            bw.write("top_keyword_en - " + topKeyword + " " + topKeywordCount);
            bw.newLine();
        }
    }
}
