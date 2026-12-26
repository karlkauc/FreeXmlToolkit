package org.fxt.freexmltoolkit.controls.jsoneditor.model;

import static org.junit.jupiter.api.Assertions.*;

import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** What the nodes save (listeners, child lists, names) must not show. */
class JsonNodeTest {

    @Test
    void recordsShareTheirPropertyNames() {
        JsonNode root = JsonNodeFactory.parse("[{\"name\": 1, \"in\": {\"name\": 2}}, {\"name\": 3}]").getRootValue();
        String first = root.getChild(0).getChild(0).getKey();
        assertEquals("name", first);
        assertSame(first, root.getChild(0).getChild(1).getChild(0).getKey());
        assertSame(first, root.getChild(1).getChild(0).getKey());
    }

    @Test
    void everyNodeHasItsOwnId() {
        JsonPrimitive node = new JsonPrimitive("a");
        assertEquals(node.getId(), node.getId());
        assertNotEquals(node.getId(), new JsonPrimitive("a").getId());
        assertNotEquals(node.getId(), node.deepCopy().getId());
    }

    @Test
    void listenersHearChangesAndCanBeRemoved() {
        JsonPrimitive node = new JsonPrimitive("a");
        List<String> heard = new ArrayList<>();
        PropertyChangeListener all = e -> heard.add(e.getPropertyName() + "=" + e.getNewValue());
        node.removePropertyChangeListener(all); // none was ever added
        node.removePropertyChangeListener("value", all);
        node.setValue("b");
        node.addPropertyChangeListener(all);
        node.addPropertyChangeListener("key", all);
        node.setValue("c");
        node.setKey("k");
        node.removePropertyChangeListener(all);
        node.removePropertyChangeListener("key", all);
        node.setValue("d");
        assertEquals(List.of("value=c", "key=k", "key=k"), heard);
    }

    @Test
    void aValueWithoutChildrenAnswersLikeAnEmptyContainer() {
        JsonPrimitive leaf = new JsonPrimitive("a");
        JsonPrimitive other = new JsonPrimitive("b");
        assertTrue(leaf.getChildren().isEmpty());
        assertFalse(leaf.hasChildren());
        assertFalse(leaf.removeChild(other));
        assertFalse(leaf.removeChild(null));
        assertNull(leaf.removeChild(0));
        assertEquals(-1, leaf.indexOf(other));
        assertNull(leaf.getChild(0));

        leaf.addChild(other);
        assertEquals(List.of(other), leaf.getChildren());
        assertTrue(new JsonPrimitive("c").getChildren().isEmpty(), "other values are not affected");
    }
}
