<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" schematronEdition="2025">
  <rules>
    <rule abstract="true" id="has-id"><assert test="@id">Needs an id</assert></rule>
  </rules>
  <pattern>
    <rule context="order"><extends rule="has-id"/></rule>
  </pattern>
</schema>
