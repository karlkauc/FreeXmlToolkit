package org.fxt.freexmltoolkit.service.ai.context;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * What is known about the vocabulary of a document beyond its schema file: a search by meaning and descriptions of
 * elements, both from published reference data. Nothing here comes from the user's document, so it may be sent at every
 * {@link DataLevel}. An implementation answers from data that is already installed and opens no connection.
 */
public interface DomainKnowledge {

    /** Finds the knowledge for a document; called off the FX thread. */
    @FunctionalInterface
    interface Source {

        /** No knowledge about any document. */
        Source NONE = xml -> Optional.empty();

        /** The knowledge about this kind of document, or empty when there is none or it is not installed. */
        Optional<DomainKnowledge> forDocument(String xml);
    }

    /**
     * An element that fits a question.
     *
     * @param paths    where the schema declares it, the most usual place first, without namespace prefixes
     * @param children the names of the elements below it
     * @param meaning  its type and documentation in one line
     */
    record Hit(List<String> paths, List<String> children, String meaning) {
    }

    /** What the data is called in a request, for example {@code FundsXML 4.2.9}. */
    String name();

    /** The elements whose name or documentation fits a question in the user's words, the best first. */
    List<Hit> find(String question, Locale language, int limit);

    /** What is known about the element at a path (names without prefixes and positions), or empty. */
    Optional<String> describe(String path, Locale language);
}
