<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" schematronEdition="2025">
  <group id="g">
    <rule context="order[@id]"><report test="true()">Rule 1: with id</report></rule>
    <rule context="order"><report test="true()">Rule 2: any order</report></rule>
  </group>
</schema>
