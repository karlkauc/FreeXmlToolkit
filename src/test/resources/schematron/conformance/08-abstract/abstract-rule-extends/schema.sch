<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern>
    <rule abstract="true" id="has-id">
      <assert test="@id">Needs an id</assert>
    </rule>
    <rule abstract="true" id="positive-total">
      <!-- an abstract rule may extend another one -->
      <extends rule="has-id"/>
      <assert test="number(@total) ge 0">Negative total</assert>
    </rule>
    <rule context="order">
      <extends rule="positive-total"/>
      <report test="count(item) gt 1">Several items</report>
    </rule>
  </pattern>
</schema>
