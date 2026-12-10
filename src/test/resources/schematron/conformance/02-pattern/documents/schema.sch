<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern documents="'data/codes.xml'">
    <!-- the pattern checks the subordinate document, not the instance -->
    <rule context="code">
      <assert test="@label">Code <value-of select="@value"/> has no label</assert>
    </rule>
  </pattern>
  <pattern>
    <rule context="order"><assert test="@id">Missing id</assert></rule>
  </pattern>
</schema>
