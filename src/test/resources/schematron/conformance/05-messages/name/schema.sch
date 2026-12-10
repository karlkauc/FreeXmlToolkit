<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <ns prefix="b" uri="urn:b"/>
  <pattern>
    <rule context="*[@code]">
      <!-- @path is "an expression ... that returns a string that is the name of a node" (5.4.7): name(...) -->
      <report test="true()">element <name/>, attribute <name path="name(@code)"/>, parent <name path="local-name(..)"/></report>
    </rule>
  </pattern>
</schema>
