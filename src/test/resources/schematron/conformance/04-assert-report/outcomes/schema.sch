<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern>
    <rule context="order">
      <assert test="true()">never: assert true</assert>
      <assert test="false()">always: assert false</assert>
      <report test="true()">always: report true</report>
      <report test="false()">never: report false</report>
      <!-- the effective boolean value of a node-set / string / number -->
      <assert test="item">has items</assert>
      <assert test="@id">has an id</assert>
      <report test="@missing">never: empty node-set</report>
      <report test="''">never: empty string</report>
      <report test="0">never: zero</report>
      <report test="'x'">non-empty string</report>
    </rule>
  </pattern>
</schema>
