<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" schematronEdition="2025">
  <group abstract="true" id="checks">
    <rule context="$element"><report test="true()">Rule A on <name/></report></rule>
    <rule context="$element"><report test="$flagged">Rule B on <name/></report></rule>
  </group>
  <group is-a="checks">
    <param name="element" value="order"/>
    <param name="flagged" value="@id"/>
  </group>
</schema>
