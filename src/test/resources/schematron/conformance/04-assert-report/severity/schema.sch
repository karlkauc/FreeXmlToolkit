<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <let name="level" value="'fatal'"/>
  <pattern>
    <rule context="order[1]">
      <assert test="false()" severity="info">i</assert>
      <assert test="false()" severity="warning">w</assert>
      <assert test="false()" severity="error">e</assert>
      <assert test="false()" severity="fatal">f</assert>
      <report test="true()" severity="info">ri</report>
      <report test="true()" severity="warning">rw</report>
      <report test="true()" severity="error">re</report>
      <report test="true()" severity="fatal">rf</report>
      <!-- a variable (dynamic severity) -->
      <assert test="false()" severity="$level">dynamic</assert>
      <!-- severity wins over role -->
      <assert test="false()" severity="info" role="error">severity over role</assert>
    </rule>
  </pattern>
</schema>
