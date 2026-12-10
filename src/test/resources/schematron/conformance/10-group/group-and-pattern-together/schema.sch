<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" schematronEdition="2025">
  <pattern>
    <rule context="order[@id]"><report test="true()">Pattern rule 1</report></rule>
    <rule context="order"><report test="true()">Pattern rule 2</report></rule>
  </pattern>
  <group>
    <rule context="order"><report test="true()">Group rule A</report></rule>
    <rule context="order[number(@total) lt 0]"><report test="true()">Group rule B</report></rule>
  </group>
</schema>
