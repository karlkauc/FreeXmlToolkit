<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" schematronEdition="2025">
  <rules>
    <rule abstract="true" id="has-id"><assert test="@id">Needs an id</assert></rule>
  </rules>
  <group>
    <let name="limit" value="0"/>
    <rule context="order">
      <extends rule="has-id"/>
      <assert test="number(@total) ge $limit">Below <value-of select="$limit"/></assert>
    </rule>
    <rule context="order"><report test="@id">Has id</report></rule>
  </group>
</schema>
