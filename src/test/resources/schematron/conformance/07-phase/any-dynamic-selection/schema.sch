<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" schematronEdition="2025">
  <phase id="big" when="sum(//@total) gt 100"><active pattern="a"/></phase>
  <phase id="small" when="true()"><active pattern="b"/></phase>
  <pattern id="a"><rule context="order"><report test="true()">Big</report></rule></pattern>
  <pattern id="b"><rule context="order"><report test="true()">Small</report></rule></pattern>
</schema>
