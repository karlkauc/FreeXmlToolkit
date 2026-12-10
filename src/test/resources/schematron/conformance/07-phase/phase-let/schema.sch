<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" defaultPhase="p">
  <phase id="p">
    <let name="what" value="'from the phase'"/>
    <active pattern="a"/>
  </phase>
  <pattern id="a">
    <rule context="order[1]"><report test="true()">Value <value-of select="$what"/></report></rule>
  </pattern>
</schema>
