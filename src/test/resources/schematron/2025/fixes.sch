<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" schematronEdition="2025"
        xmlns:sqf="http://www.schematron-quickfix.com/validator/process">
  <extends href="fix-library.sch"/>
  <group>
    <rule context="order">
      <extends rule="needs-id"/>
    </rule>
    <rule context="item">
      <assert test="number(@qty) gt 0" id="item-qty" sqf:fix="set-qty">Quantity must be positive</assert>
      <sqf:fix id="set-qty">
        <sqf:description><sqf:title>Set the quantity to 1</sqf:title></sqf:description>
        <sqf:replace match="@qty" node-type="attribute" target="qty" select="'1'"/>
      </sqf:fix>
    </rule>
  </group>
</schema>
