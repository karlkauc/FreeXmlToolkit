<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <let name="schemaLevel" value="'S'"/>
  <pattern>
    <let name="patternLevel" value="'P'"/>
    <rule context="order[1]">
      <let name="ruleLevel" value="concat($schemaLevel, $patternLevel, 'R')"/>
      <report test="$ruleLevel = 'SPR'">levels <value-of select="$schemaLevel"/> <value-of select="$patternLevel"/> <value-of select="$ruleLevel"/></report>
    </rule>
  </pattern>
</schema>
