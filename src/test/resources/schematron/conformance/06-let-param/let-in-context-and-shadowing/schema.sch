<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <let name="minimum" value="0"/>
  <pattern>
    <rule context="order[number(@total) lt $minimum]">
      <let name="minimum" value="-100"/>
      <report test="true()">Below 0 (local minimum <value-of select="$minimum"/>)</report>
    </rule>
  </pattern>
</schema>
