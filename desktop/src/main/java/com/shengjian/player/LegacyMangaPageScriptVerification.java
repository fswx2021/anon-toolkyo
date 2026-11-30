package com.shengjian.player;

import org.json.JSONArray;
import org.json.JSONObject;
import org.jsoup.Jsoup;

import java.util.ArrayList;
import java.util.List;

/** Offline checks for the read-only page methods used by imported manga rules. */
public final class LegacyMangaPageScriptVerification {
    private LegacyMangaPageScriptVerification() {}

    public static void main(String[] args) throws Exception {
        verify();
    }

    static void verify() throws Exception {
        String base = "https://sample.invalid/book/";
        String html = "<div data-id='42'>sample<a href='chapter/1'>Chapter</a></div>";
        YiciyuanScript.PageAccess page = new YiciyuanScript.PageAccess(html, (selector, override, nodes) -> {
            if (override != null) {
                require(nodes && selector.equals("$.chapters[*]"), "local JSON selection");
                JSONArray chapters = new JSONObject(override).getJSONArray("chapters");
                List<Object> selected = new ArrayList<>();
                for (int i = 0; i < chapters.length(); i++) selected.add(chapters.get(i));
                return selected;
            }
            var document = Jsoup.parse(html);
            if (nodes) return new ArrayList<>(document.select(selector));
            return List.of("", document.select("a").attr(selector));
        });
        YiciyuanScript.MangaVariables variables = new YiciyuanScript.MangaVariables();
        Object htmlFields = YiciyuanScript.evaluateYiciyuan("@js:[src.includes('data-id'), "
                + "java.getString('href',false), java.getString('href',true), java.getElements('a').get(0).text(), "
                + "java.atob('L2NoYXB0ZXI='), java.t2s('episode'), typeof java.ajax, typeof java.fetch]",
                "different current row", base, variables, page);
        require(htmlFields instanceof JSONArray, "legacy page script output");
        JSONArray fields = (JSONArray) htmlFields;
        require(fields.getBoolean(0), "script sees the loaded page");
        require(fields.getString(1).equals("chapter/1"), "relative field");
        require(fields.getString(2).equals(base + "chapter/1"), "resolved field");
        require(fields.getString(3).equals("Chapter"), "selected element accessor");
        require(fields.getString(4).equals("/chapter"), "legacy base64 helper");
        require(fields.getString(5).equals("episode"), "plain text input");
        require(fields.getString(6).equals("undefined") && fields.getString(7).equals("undefined"),
                "legacy scripts gain no network methods");

        Object jsonFields = YiciyuanScript.evaluateYiciyuan("@js:java.setContent('{\"chapters\":[{\"title\":\"one\"}]}');"
                + "java.getElements('$.chapters[*]').map(chapter => chapter.title)[0]", html, base, variables, page);
        require("one".equals(jsonFields), "replacement document exposes JSON rows");
        Object nextScript = YiciyuanScript.evaluateYiciyuan("@js:java.getElements('a').length", html, base, variables, page);
        require(nextScript instanceof Number && ((Number) nextScript).intValue() == 1, "replacement is evaluation-local");
        var initialData = new YiciyuanScript.PageAccess("<script>window.__NUXT__=(function(){return {title:typeof java};})();</script>",
                (selector, replacement, nodes) -> List.of());
        Object nuxt = YiciyuanScript.evaluateYiciyuan("@js:java.readNuxt()", "", base, variables, initialData);
        require(nuxt instanceof org.json.JSONObject && "undefined".equals(((org.json.JSONObject) nuxt).getString("title")),
                "page data cannot access the imported rule's bridge");
        System.out.println("Legacy manga page-script checks passed");
    }

    private static void require(boolean passed, String description) {
        if (!passed) throw new AssertionError(description);
    }
}
