package org.fxt.freexmltoolkit.controls.v2.xmleditor.view;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.fxt.freexmltoolkit.controls.v2.xmleditor.editor.XmlEditorContext;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNode;

/**
 * The grid canvas over an XML instance document: the shared
 * {@link GridCanvasView} bound to an {@link XmlEditorContext} through {@link XmlGridAdapter}.
 *
 * <p>Rendering, scrolling, hit-testing, keyboard navigation, inline editing and search live
 * in the generic base; this class only fixes the model type and keeps the historical name
 * used by the shell ({@code XmlGridView}) and the tests.</p>
 *
 * @author Claude Code
 * @since 2.0
 */
public class XmlCanvasView extends GridCanvasView<XmlNode> {

    public XmlCanvasView(XmlEditorContext context) {
        super(new XmlGridAdapter(context));
    }

    /**
     * @return the members of the repeating group selected as a whole (its name cell, no row of its
     *         table), in document order, or an empty list
     */
    public List<XmlElement> selectedGroupElements() {
        return wholeGroup(selectedGroupMembers(), getSelectedNode());
    }

    /**
     * @param members  the members of a repeating group (see {@link FlatRow#getTableMembers()})
     * @param selected the selected node; the group's row stands for its first member
     * @return the members as elements when {@code selected} stands for the whole group of at least
     *         two, else an empty list
     */
    static List<XmlElement> wholeGroup(List<?> members, XmlNode selected) {
        if (members == null || members.size() < 2 || selected == null || members.get(0) != selected) {
            return List.of();
        }
        List<XmlElement> elements = new ArrayList<>(members.size());
        for (Object member : members) {
            if (!(member instanceof XmlElement element)) {
                return List.of();
            }
            elements.add(element);
        }
        return elements;
    }

    /** @return the XML of the elements, one per line (Copy Node of a whole repeating group) */
    public static String serialize(List<XmlElement> elements) {
        return elements.stream().map(element -> element.serialize(0)).collect(Collectors.joining("\n"));
    }
}
