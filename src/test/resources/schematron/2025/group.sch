<?xml version="1.0" encoding="UTF-8"?>
<!-- ISO Schematron 2025: in a group every rule fires, not only the first matching one -->
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" schematronEdition="2025">
  <group id="order-checks">
    <rule context="order">
      <assert test="@id" id="needs-id">An order needs an id</assert>
    </rule>
    <rule context="order">
      <assert test="number(@total) ge 0" id="non-negative">The total of an order must not be negative</assert>
    </rule>
  </group>
</schema>
