package com.solucao.hipatec;

import java.io.*;
import java.nio.file.*;
import org.apache.pdfbox.cos.*;
import org.apache.pdfbox.pdmodel.*;

/** Real parsed page, transparency group, tagged document and decimal page labels. */
final class RealisticPdfFixture {
    static byte[] create(String action) throws IOException {
        try(var doc=org.apache.pdfbox.Loader.loadPDF(Files.readAllBytes(Path.of("src/test/resources/block7/aula.pdf")))) {
            var page=doc.getPage(0);var catalog=doc.getDocumentCatalog().getCOSObject();
            var group=new COSDictionary();group.setName("Type","Group");group.setName("S","Transparency");group.setName("CS","DeviceRGB");page.getCOSObject().setItem("Group",group);
            var root=new COSDictionary();root.setName("Type","StructTreeRoot");
            var document=new COSDictionary();document.setName("Type","StructElem");document.setName("S","Document");document.setItem("P",root);
            var paragraph=new COSDictionary();paragraph.setName("Type","StructElem");paragraph.setName("S","P");paragraph.setItem("P",document);paragraph.setItem("Pg",page);paragraph.setInt("K",0);
            document.setItem("K",paragraph);root.setItem("K",document);catalog.setItem("StructTreeRoot",root);
            // Parent tree and marked content match K/MCID, as in a tagged export.
            page.getCOSObject().setInt("StructParents",0);
            var parents=new COSDictionary();var parentNums=new COSArray();var parentEntries=new COSArray();parentEntries.add(paragraph);
            parentNums.add(COSInteger.ZERO);parentNums.add(parentEntries);parents.setItem("Nums",parentNums);root.setItem("ParentTree",parents);root.setInt("ParentTreeNextKey",1);
            try(var stream=new PDPageContentStream(doc,page,PDPageContentStream.AppendMode.APPEND,true,true)) {
                var properties=new COSDictionary();properties.setInt("MCID",0);
                stream.beginMarkedContent(COSName.getPDFName("P"),org.apache.pdfbox.pdmodel.documentinterchange.markedcontent.PDPropertyList.create(properties));
                stream.beginText();stream.setFont(new org.apache.pdfbox.pdmodel.font.PDType1Font(org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA),12);
                stream.newLineAtOffset(20,60);stream.showText("Material de aula - PDF realista");stream.endText();stream.endMarkedContent();
            }
            var mark=new COSDictionary();mark.setBoolean("Marked",true);catalog.setItem("MarkInfo",mark);
            var labels=new COSDictionary();var nums=new COSArray();nums.add(COSInteger.ZERO);var decimal=new COSDictionary();decimal.setName("S","D");nums.add(decimal);labels.setItem("Nums",nums);catalog.setItem("PageLabels",labels);
            if(action!=null) {
                var link=new COSDictionary();link.setName("Type","Annot");link.setName("Subtype","Link");var rect=new COSArray();for(int n:new int[]{20,20,100,40})rect.add(COSInteger.get(n));link.setItem("Rect",rect);
                var a=new COSDictionary();a.setName("S",action);
                if(action.equals("GoTo")){var dest=new COSArray();dest.add(page);dest.add(COSName.getPDFName("Fit"));a.setItem("D",dest);}
                if(action.equals("URI"))a.setString("URI","https://example.test");
                if(action.equals("JavaScript"))a.setString("JS","app.alert('test')");
                if(action.equals("Launch"))a.setString("F","test.txt");
                link.setItem("A",a);var annots=new COSArray();annots.add(link);page.getCOSObject().setItem("Annots",annots);
            }
            var out=new ByteArrayOutputStream();doc.save(out);return out.toByteArray();
        }
    }
}
