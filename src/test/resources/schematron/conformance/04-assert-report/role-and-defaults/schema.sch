<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern>
    <rule context="order[1]">
      <assert test="false()">assert default</assert>
      <report test="true()">report default</report>
      <assert test="false()" role="warning">role warning</assert>
      <report test="true()" role="error">role error</report>
      <!-- a role that is no severity is kept as the finding's kind -->
      <assert test="false()" role="business">role business</assert>
    </rule>
  </pattern>
</schema>
