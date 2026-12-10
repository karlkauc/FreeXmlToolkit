<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern>
    <rule context="order[1]">
      <report test="true()">string: <value-of select="@id"/></report>
      <report test="true()">number: <value-of select="sum(item/@qty) * 1.5"/></report>
      <report test="true()">sequence: <value-of select="item/@qty"/></report>
      <report test="true()">empty: [<value-of select="@missing"/>]</report>
      <report test="true()">count <value-of select="count(item)"/> of <value-of select="count(../order)"/></report>
    </rule>
  </pattern>
</schema>
