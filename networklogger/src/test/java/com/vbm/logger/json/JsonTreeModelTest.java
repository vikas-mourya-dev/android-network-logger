package com.vbm.logger.json;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class JsonTreeModelTest {

    private static final String BODY = "{\"user\":{\"name\":\"Ann\",\"email\":\"ann@example.com\"},"
            + "\"posts\":[{\"title\":\"Hello\"},{\"title\":\"username tips\"}],\"count\":2}";

    private static JsonTreeModel model() {
        return new JsonTreeModel(JsonTreeParser.parse(BODY).getRoot());
    }

    private static JsonNode child(JsonNode node, int... path) {
        JsonNode n = node;
        for (int i : path) {
            n = n.getChildren().get(i);
        }
        return n;
    }

    @Test
    public void smallBodies_openFullyExpanded() {
        // root, user, name, email, posts, [0], title, [1], title, count
        assertEquals(10, model().getVisibleNodes().size());
    }

    @Test
    public void collapseAll_keepsTopLevelMembersVisible() {
        JsonTreeModel model = model();
        model.collapseAll();
        List<JsonNode> rows = model.getVisibleNodes();
        assertEquals(4, rows.size()); // root, user, posts, count
        assertEquals("count", rows.get(3).getKey());

        model.expandAll();
        assertEquals(10, model.getVisibleNodes().size());
    }

    @Test
    public void toggle_collapsesAndExpandsOneNode() {
        JsonTreeModel model = model();
        JsonNode posts = child(model.getRoot(), 1);
        model.toggle(posts);
        assertEquals(6, model.getVisibleNodes().size());
        model.toggle(posts);
        assertEquals(10, model.getVisibleNodes().size());
    }

    @Test
    public void search_matchesKeysAndValuesCaseInsensitively() {
        JsonTreeModel model = model();
        model.search("NAME", JsonTreeModel.SearchScope.ALL);
        // key "name", and value "username tips".
        assertEquals(2, model.getMatchCount());
        assertTrue(model.keyMatches(child(model.getRoot(), 0, 0)));
        assertTrue(model.valueMatches(child(model.getRoot(), 1, 1, 0)));
    }

    @Test
    public void search_respectsScope() {
        JsonTreeModel model = model();
        model.search("name", JsonTreeModel.SearchScope.KEYS);
        assertEquals(1, model.getMatchCount());
        assertEquals("name", child(model.getRoot(), 0, 0).getKey());

        model.search("name", JsonTreeModel.SearchScope.VALUES);
        assertEquals(1, model.getMatchCount());
        assertTrue(model.isMatch(child(model.getRoot(), 1, 1, 0)));
        assertFalse(model.isMatch(child(model.getRoot(), 0, 0)));
    }

    @Test
    public void search_expandsPathsToMatches() {
        JsonTreeModel model = model();
        model.collapseAll();
        model.search("tips", JsonTreeModel.SearchScope.ALL);
        JsonNode match = child(model.getRoot(), 1, 1, 0);
        assertTrue(model.getVisibleNodes().contains(match));
        assertEquals(model.getVisibleNodes().indexOf(match), model.getCurrentMatchPosition());
    }

    @Test
    public void matchNavigation_wrapsAndReexpandsCollapsedPaths() {
        JsonTreeModel model = model();
        model.search("title", JsonTreeModel.SearchScope.KEYS);
        assertEquals(2, model.getMatchCount());
        assertEquals(0, model.getCurrentMatchIndex());

        model.nextMatch();
        assertEquals(1, model.getCurrentMatchIndex());

        model.collapseAll();
        int position = model.nextMatch();
        assertEquals(0, model.getCurrentMatchIndex());
        assertEquals(child(model.getRoot(), 1, 0, 0), model.getVisibleNodes().get(position));

        model.previousMatch();
        assertEquals(1, model.getCurrentMatchIndex());
    }

    @Test
    public void emptyQuery_clearsSearch() {
        JsonTreeModel model = model();
        model.search("ann", JsonTreeModel.SearchScope.ALL);
        assertEquals(2, model.getMatchCount());
        model.search("  ", JsonTreeModel.SearchScope.ALL);
        assertEquals(0, model.getMatchCount());
        assertEquals(-1, model.getCurrentMatchPosition());
    }

    @Test
    public void summaryAndCopyText() {
        JsonNode root = model().getRoot();
        assertEquals("{3 keys}", JsonTreeModel.summary(root));
        assertEquals("[2 items]", JsonTreeModel.summary(child(root, 1)));
        assertEquals("{1 key}", JsonTreeModel.summary(child(root, 1, 0)));
        assertEquals("Ann", JsonTreeModel.copyText(child(root, 0, 0)));
        assertEquals("2", JsonTreeModel.copyText(child(root, 2)));
        assertEquals("{\n  \"title\": \"Hello\"\n}", JsonTreeModel.copyText(child(root, 1, 0)));
    }

    @Test
    public void path_usesDotsForIdentifiersAndBracketsOtherwise() {
        JsonNode root = model().getRoot();
        assertEquals("$", JsonTreeModel.path(root));
        assertEquals("$.user.name", JsonTreeModel.path(child(root, 0, 0)));
        assertEquals("$.posts[1].title", JsonTreeModel.path(child(root, 1, 1, 0)));

        JsonNode odd = JsonTreeParser.parse("{\"content-type\":{\"a\\\"b\":1}}").getRoot();
        assertEquals("$[\"content-type\"]", JsonTreeModel.path(child(odd, 0)));
        assertEquals("$[\"content-type\"][\"a\\\"b\"]", JsonTreeModel.path(child(odd, 0, 0)));
    }

    @Test
    public void setSubtreeExpanded_affectsOnlyThatBranch() {
        JsonTreeModel model = model();
        model.collapseAll();
        JsonNode posts = child(model.getRoot(), 1);
        model.setSubtreeExpanded(posts, true);
        // root, user (collapsed), posts, [0], title, [1], title, count
        assertEquals(8, model.getVisibleNodes().size());
        assertFalse(child(model.getRoot(), 0).isExpanded());

        model.setSubtreeExpanded(posts, false);
        assertEquals(4, model.getVisibleNodes().size());
        assertEquals(10, model.getNodeCount());
    }
}
