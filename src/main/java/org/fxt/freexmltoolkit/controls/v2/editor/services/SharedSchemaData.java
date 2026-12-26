package org.fxt.freexmltoolkit.controls.v2.editor.services;

import java.io.File;
import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.fxt.freexmltoolkit.controls.shell.editor.DiskStamp;
import org.fxt.freexmltoolkit.domain.XsdDocumentationData;
import org.fxt.freexmltoolkit.service.SchemaTooLargeException;
import org.fxt.freexmltoolkit.service.XsdDocumentationService;

/**
 * The parsed schemas of the open editors, one per schema file: opening several documents of the same schema (a folder of
 * XSD or XSLT files bound to a library schema) parsed it once per tab, all at the same time.
 *
 * <p>The data is held weakly, so it goes with the last editor that uses it. It is read-only once loaded and its DOM is
 * only read on the FX thread. It is reused while no file it was built from has changed on disk.</p>
 */
final class SharedSchemaData {

    /** One schema file; its monitor serializes the loads of that file. */
    private static final class Entry {
        private WeakReference<XsdDocumentationData> data = new WeakReference<>(null);
        private Map<Path, DiskStamp> stamps = Map.of();
        /** Whether a later load may reuse the data; loads that waited for it always may. */
        private boolean lasting;
        private SchemaTooLargeException tooLarge;
        private long finishedNanos;
    }

    private static final Map<Path, Entry> ENTRIES = new ConcurrentHashMap<>();

    private SharedSchemaData() {
    }

    /**
     * Worker thread: the parsed schema, shared with the other editors that use it.
     *
     * @param current what the caller holds now; loading the same schema again is a request to read it anew
     */
    static XsdDocumentationData load(File xsd, XsdDocumentationData current) throws Exception {
        long requested = System.nanoTime();
        Path path = xsd.toPath().toAbsolutePath().normalize();
        Entry entry = ENTRIES.computeIfAbsent(path, p -> new Entry());
        synchronized (entry) {
            boolean waitedForIt = entry.finishedNanos != 0 && requested - entry.finishedNanos < 0;
            if (waitedForIt && entry.tooLarge != null) {
                throw entry.tooLarge;
            }
            XsdDocumentationData shared = entry.data.get();
            if (shared != null && shared != current && (entry.lasting || waitedForIt) && unchanged(entry.stamps)) {
                return shared;
            }
            entry.data = new WeakReference<>(null);
            entry.tooLarge = null;
            long started = System.currentTimeMillis();
            DiskStamp before = DiskStamp.of(path);
            try {
                XsdDocumentationService service = new XsdDocumentationService();
                service.setXsdFilePath(xsd.getAbsolutePath());
                // IntelliSense shows a sample only for the few elements a completion lists: generating
                // all of them up front took minutes (and memory) on large, pattern-heavy schemas.
                service.setEagerSampleData(false);
                service.setSourceSnippets(false);
                service.processXsd(true);

                Map<Path, DiskStamp> stamps = new HashMap<>();
                boolean stable = before != null;
                for (Path file : service.getProcessedSchemaFiles()) {
                    DiskStamp stamp = DiskStamp.of(file);
                    // written while it was read: which version the data holds is unknown
                    stable &= stamp != null && stamp.lastModifiedMillis() < started;
                    stamps.put(file, stamp);
                }
                stamps.put(path, before);
                entry.stamps = stamps;
                // a reference that could not be resolved may resolve the next time (network, new file)
                entry.lasting = stable && !service.hasUnresolvedReferences();
                entry.data = new WeakReference<>(service.xsdDocumentationData);
                return service.xsdDocumentationData;
            } catch (SchemaTooLargeException e) {
                entry.tooLarge = e;
                throw e;
            } finally {
                entry.finishedNanos = System.nanoTime();
            }
        }
    }

    private static boolean unchanged(Map<Path, DiskStamp> stamps) {
        return stamps.entrySet().stream()
                .allMatch(e -> e.getValue() != null && e.getValue().equals(DiskStamp.of(e.getKey())));
    }
}
