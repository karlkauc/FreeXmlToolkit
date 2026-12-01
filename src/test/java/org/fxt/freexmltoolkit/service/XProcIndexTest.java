package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;

/** {@link XProcIndex}: steps, containers and explicit connections of a pipeline. */
class XProcIndexTest {

    private static final String XPL = """
            <p:declare-step xmlns:p="http://www.w3.org/ns/xproc" version="3.0" name="main">
              <p:input port="source" primary="true"/>
              <p:input port="extra"/>
              <p:output port="result" pipe="result@check"/>
              <p:option name="limit" select="10"/>
              <p:xslt name="report">
                <p:with-input port="stylesheet" href="report.xsl"/>
              </p:xslt>
              <p:for-each name="loop">
                <p:identity/>
              </p:for-each>
              <p:filter name="check" select="//item[position() le $limit]">
                <p:with-input><p:pipe step="report" port="result"/></p:with-input>
              </p:filter>
              <p:insert>
                <p:with-input port="insertion"><item/></p:with-input>
              </p:insert>
            </p:declare-step>
            """;

    @Test
    void stepsContainersAndBindings() {
        XProcIndex index = XProcIndex.of(XPL);
        XProcIndex.Step main = index.steps().get(0);
        assertEquals("declare-step", main.type());
        List<XProcIndex.Step> top = index.stepsIn(main.id());
        assertEquals(List.of("report", "loop", "check", "p:insert #4"), top.stream().map(XProcIndex.Step::label).toList());
        XProcIndex.Step loop = index.named("loop");
        assertEquals(List.of("p:identity #1"), index.stepsIn(loop.id()).stream().map(XProcIndex.Step::label).toList());

        assertEquals(2, index.declarations().stream().filter(d -> d.kind().equals("input")).count());
        assertTrue(index.declarations().stream().anyMatch(d -> d.kind().equals("input") && d.primary() && d.name().equals("source")));

        XProcIndex.Step report = index.named("report");
        assertTrue(index.bindings().stream().anyMatch(b -> b.step() == report.id() && "stylesheet".equals(b.port())
                && b.kind().equals("href") && "report.xsl".equals(b.href())));
        XProcIndex.Step check = index.named("check");
        assertTrue(index.bindings().stream().anyMatch(b -> b.step() == check.id() && b.port() == null
                && b.kind().equals("pipe") && "report".equals(b.fromStep()) && "result".equals(b.fromPort())));
        assertTrue(index.bindings().stream().anyMatch(b -> b.output() && b.step() == main.id() && "check".equals(b.fromStep())),
                "the pipeline output reads result@check");
        XProcIndex.Step insert = index.stepsIn(main.id()).get(3);
        assertTrue(index.bindings().stream().anyMatch(b -> b.step() == insert.id() && "insertion".equals(b.port())
                && b.kind().equals("inline")), "an element inside p:with-input is an inline document");
        assertEquals(1, index.uses("limit").size());
    }
}
