<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" defaultPhase="sign">
  <phase id="sign">
    <active pattern="p-sign"/>
  </phase>
  <phase id="ids">
    <let name="what" value="'identifier'"/>
    <active pattern="p-ids"/>
    <active pattern="g-items"/>
  </phase>
  <pattern id="p-sign">
    <rule context="order"><assert test="number(@total) ge 0">Negative total</assert></rule>
  </pattern>
  <pattern id="p-ids">
    <rule context="order"><assert test="@id">Missing id</assert></rule>
  </pattern>
  <group id="g-items">
    <rule context="item"><assert test="number(@qty) gt 0">No quantity</assert></rule>
  </group>
</schema>
