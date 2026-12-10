<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern>
    <!-- an abstract rule has no context and never fires on its own -->
    <rule abstract="true" id="never"><report test="true()">Abstract fired</report></rule>
    <rule context="order[1]"><report test="true()">Concrete</report></rule>
  </pattern>
</schema>
