<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" defaultPhase="only-a">
  <include href="phases.sch"/>
  <pattern id="a">
    <rule context="order"><assert test="@id" diagnostics="why">Missing id</assert></rule>
  </pattern>
  <pattern id="b">
    <rule context="order"><assert test="number(@total) ge 0">Negative total</assert></rule>
  </pattern>
  <include href="diagnostics.sch"/>
</schema>
