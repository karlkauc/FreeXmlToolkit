package org.fxt.freexmltoolkit.service.xslt.blocks.values;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues.Pass;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues.Tally;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues.Value;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ProbeInstrumenter.Kind;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ProbeInstrumenter.Probe;

import net.sf.saxon.s9api.Message;
import net.sf.saxon.s9api.QName;
import net.sf.saxon.s9api.XdmNode;

/**
 * Assigns the messages of the probes to the passes of the loops, templates and functions. A probe only says that a pass
 * begins, never that it ends (a probe at the end of a template would undo Saxon's tail calls). That a template has returned
 * is seen from the next probe of its caller: within one pass the probes report in ascending order.
 */
final class ProbeCollector {

    /** Passes whose values are kept, for one loop within one pass of what is around it. */
    static final int MAX_PASSES = 200;
    /** Passes whose values are kept, for one loop over the whole run. */
    static final int MAX_PASSES_IN_TOTAL = 1000;
    /** Values and passes kept in all. */
    static final int MAX_KEPT = 20_000;
    /** Passes remembered as possibly not finished; only a recursion deeper than that would be sorted wrongly. */
    private static final int MAX_OPEN = 5_000;

    private static final QName BLOCK = new QName("b");
    private static final QName ITEMS = new QName("n");
    private static final QName VALUE = new QName("v");
    private static final QName ERROR = new QName("e");
    private static final QName POSITION = new QName("i");
    private static final QName LAST = new QName("l");

    private final List<Probe> probes;
    private final Map<Integer, Integer> loops;
    private final List<Pass> open = new ArrayList<>();
    private final Map<Integer, List<Pass>> passes = new HashMap<>();
    private final Map<Integer, Tally> tallies = new HashMap<>();
    /** How often an expression of the builder ended with an error, by its key. */
    private final Map<Integer, Integer> failed = new HashMap<>();
    private int kept;

    ProbeCollector(ProbeInstrumenter.Instrumented stylesheet) {
        this.probes = stylesheet.probes();
        this.loops = stylesheet.loops();
    }

    Map<Integer, List<Pass>> passes() {
        return passes;
    }

    Map<Integer, Tally> tallies() {
        return tallies;
    }

    Map<Integer, Integer> failed() {
        return failed;
    }

    boolean isFull() {
        return kept >= MAX_KEPT;
    }

    /** @return whether the message was one of a probe */
    boolean accept(Message message) {
        XdmNode content = message.getContent();
        for (XdmNode child : content.children()) {
            QName name = child.getNodeName();
            if (name != null && ProbeInstrumenter.NAMESPACE.equals(name.getNamespace())) {
                report(Integer.parseInt(child.getAttributeValue(BLOCK)), child);
                return true;
            }
        }
        // the error of an expression inside a probe is reported as a message at the probe's place, without the element
        return false;
    }

    private void report(int number, XdmNode values) {
        Probe probe = probes.get(number);
        if (probe.kind() == Kind.PASS) {
            begin(number, probe, number(values, POSITION), number(values, LAST));
            return;
        }
        String error = values.getAttributeValue(ERROR);
        String text = error == null ? values.getAttributeValue(VALUE) : "";
        boolean holds = "true".equals(text);
        Value value = probe.kind() == Kind.TEST ? new Value(holds ? 1 : 0, "")
                : new Value(number(values, ITEMS), text.length() > ProbeInstrumenter.MAX_VALUE_CHARS
                        ? text.substring(0, ProbeInstrumenter.MAX_VALUE_CHARS) + "…" : text);
        if (error == null) {
            tallies.merge(probe.block(), new Tally(0, 0, 0).plus(value), (all, one) -> all.plus(value));
        } else {
            failed.merge(probe.block(), 1, Integer::sum);
        }
        for (int i = open.size() - 1; i >= 0; i--) {
            Pass pass = open.get(i);
            if (pass.scope == probe.scope() && pass.lastProbe < number) {
                returnTo(i);
                pass.lastProbe = number;
                if (pass.kept) {
                    if (error == null) {
                        pass.values.put(probe.block(), value);
                    } else {
                        pass.errors.put(probe.block(), error);
                    }
                    kept++;
                }
                return;
            }
        }
    }

    private void begin(int number, Probe probe, int position, int size) {
        Integer around = loops.get(probe.block());
        Pass parent = null;
        if (around != null) {
            for (int i = open.size() - 1; i >= 0 && parent == null; i--) {
                Pass pass = open.get(i);
                boolean here = position == 1 ? pass.lastProbe < number
                        : pass.lastProbe == number && pass.loopPosition == position - 1 && pass.loopSize == size;
                if (pass.scope == around && here) {
                    returnTo(i);
                    parent = pass;
                    parent.lastProbe = number;
                    parent.loopPosition = position;
                    parent.loopSize = size;
                }
            }
        } else {
            tallies.merge(probe.block(), new Tally(1, 0, 0),
                    (all, one) -> new Tally(all.evaluated() + 1, 0, 0));
        }
        List<Pass> siblings = passes.computeIfAbsent(probe.block(), k -> new ArrayList<>());
        boolean keep = siblings.size() < MAX_PASSES_IN_TOTAL && position <= MAX_PASSES
                && (around == null ? siblings.size() < MAX_PASSES : parent != null && parent.kept);
        Pass pass = new Pass(probe.block(), parent, around == null ? siblings.size() + 1 : position, size, keep);
        if (keep) {
            siblings.add(pass);
            kept++;
        }
        if (open.size() >= MAX_OPEN) {
            open.subList(1, MAX_OPEN / 2).clear();
        }
        open.add(pass);
    }

    private void returnTo(int index) {
        open.subList(index + 1, open.size()).clear();
    }

    private static int number(XdmNode values, QName attribute) {
        String text = values.getAttributeValue(attribute);
        return text == null ? 0 : Integer.parseInt(text);
    }
}
