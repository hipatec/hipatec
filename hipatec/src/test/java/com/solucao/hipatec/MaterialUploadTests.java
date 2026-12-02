package com.solucao.hipatec;

import com.solucao.hipatec.service.MaterialUploadStorage;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class MaterialUploadTests {
    @TempDir Path root;
    MaterialUploadStorage storage;
    byte[] pdf,mp4;
    static String sha(byte[] bytes)throws Exception{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));}
    MaterialUploadStorage fresh() {
        var s=new MaterialUploadStorage();ReflectionTestUtils.setField(s,"directory",root.toString());
        ReflectionTestUtils.setField(s,"courseQuota",128L*1024*1024);ReflectionTestUtils.setField(s,"authorQuota",256L*1024*1024);ReflectionTestUtils.setField(s,"totalQuota",1024L*1024*1024);return s;
    }
    @BeforeEach void setup()throws Exception {
        Files.setPosixFilePermissions(root,PosixFilePermissions.fromString("rwx------"));storage=fresh();
        pdf=Files.readAllBytes(Path.of("src/test/resources/block7/aula.pdf"));mp4=Files.readAllBytes(Path.of("src/test/resources/block7/aula.mp4"));
    }
    MaterialUploadStorage.Receipt put(int course,int author,String intention,String type,byte[] bytes)throws Exception{return storage.store(course,author,0,intention,type,sha(bytes),bytes);}
    @Test void durableRestartIntentHashAndOwnership()throws Exception {
        String key=UUID.randomUUID().toString();var r=put(1,7,key,"PDF",pdf);
        assertEquals(r,put(1,7,key,"PDF",pdf));assertEquals(r,fresh().status(1,7,key));assertNull(storage.status(2,7,key));
        assertEquals(1,Files.list(root).filter(p->p.toString().endsWith(".blob")).count());
        assertThrows(ResponseStatusException.class,()->put(1,7,key,"VIDEO",mp4));
        assertThrows(ResponseStatusException.class,()->storage.bind(2,7,0,r.referencia(),false));
        assertThrows(ResponseStatusException.class,()->storage.bind(1,8,0,r.referencia(),false));
        assertThrows(ResponseStatusException.class,()->storage.bind(1,7,1,r.referencia(),false));
        storage.bind(1,7,1,r.referencia(),true);
        assertThrows(ResponseStatusException.class,()->storage.bind(1,7,0,r.referencia().replace(".pdf",".mp4"),false));
        assertThrows(ResponseStatusException.class,()->storage.resource(1,r.referencia().replace(".pdf",".mp4")));
        try(var in=fresh().resource(1,r.referencia()).getInputStream()){assertArrayEquals(pdf,in.readAllBytes());}
    }
    @Test void effectiveLimitsAndQuotaIncludingReservations()throws Exception {
        byte[] atLimit=Arrays.copyOf(pdf,10*1024*1024);Arrays.fill(atLimit,pdf.length,atLimit.length,(byte)' ');
        put(1,7,UUID.randomUUID().toString(),"PDF",atLimit);
        assertEquals(413,assertThrows(ResponseStatusException.class,()->put(1,7,UUID.randomUUID().toString(),"PDF",Arrays.copyOf(atLimit,atLimit.length+1))).getStatusCode().value());
        ReflectionTestUtils.setField(storage,"courseQuota",(long)atLimit.length);
        assertEquals(507,assertThrows(ResponseStatusException.class,()->put(1,7,UUID.randomUUID().toString(),"PDF",pdf)).getStatusCode().value());
        ReflectionTestUtils.setField(storage,"authorQuota",(long)atLimit.length);
        assertEquals(507,assertThrows(ResponseStatusException.class,()->put(2,7,UUID.randomUUID().toString(),"PDF",pdf)).getStatusCode().value());
        ReflectionTestUtils.setField(storage,"totalQuota",(long)atLimit.length);
        assertEquals(507,assertThrows(ResponseStatusException.class,()->put(2,8,UUID.randomUUID().toString(),"PDF",pdf)).getStatusCode().value());
    }
    @Test void videoContainerRealAndExactLimit()throws Exception {
        put(1,7,UUID.randomUUID().toString(),"VIDEO",mp4);
        byte[] full=Arrays.copyOf(mp4,32*1024*1024);var b=java.nio.ByteBuffer.wrap(full);b.position(mp4.length);b.putInt(full.length-mp4.length);b.put("free".getBytes());
        put(1,7,UUID.randomUUID().toString(),"VIDEO",full);
        assertEquals(413,assertThrows(ResponseStatusException.class,()->put(1,7,UUID.randomUUID().toString(),"VIDEO",Arrays.copyOf(full,full.length+1))).getStatusCode().value());
        assertEquals(415,assertThrows(ResponseStatusException.class,()->put(1,7,UUID.randomUUID().toString(),"VIDEO",Arrays.copyOf(mp4,40))).getStatusCode().value());
        assertEquals(415,assertThrows(ResponseStatusException.class,()->put(1,7,UUID.randomUUID().toString(),"PDF",mp4)).getStatusCode().value());
    }
    @Test void realisticTransparencyTagsLabelsAndInternalGoToAccepted() throws Exception {
        for(String action:new String[]{null,"GoTo"}) put(1,7,UUID.randomUUID().toString(),"PDF",RealisticPdfFixture.create(action));
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"Table", "Layout", "Revisions", "TableNoType", "LayoutNoType", "RevisionsNoType"})
    void structureAttributesWithoutActionSubtypeAccepted(String kind) throws Exception {
        byte[] bytes=structureAttributesPdf(kind,null,null);
        var receipt=put(1,7,UUID.randomUUID().toString(),"PDF",bytes);
        try(var in=storage.resource(1,receipt.referencia()).getInputStream()) {
            assertArrayEquals(bytes,in.readAllBytes());
        }
    }
    @Test void structureAttributesDoNotHideActiveKeysOrActions() throws Exception {
        for(String kind:List.of("Revisions", "RevisionsNoType")) for(String edge:List.of("A","AA","OpenAction","Next","Type")) {
            for(String subtype:List.of("URI","Launch","JavaScript")) {
                byte[] bytes=structureAttributesPdf(kind,edge,subtype);
                assertEquals(415,assertThrows(ResponseStatusException.class,
                    ()->put(1,7,UUID.randomUUID().toString(),"PDF",bytes)).getStatusCode().value(),edge+subtype);
            }
        }
        for(String kind:List.of("Layout", "LayoutNoType")) for(String key:List.of("URI","Launch","JavaScript","JS")) {
            byte[] bytes=structureAttributesPdf(kind,"Key",key);
            assertEquals(415,assertThrows(ResponseStatusException.class,
                ()->put(1,7,UUID.randomUUID().toString(),"PDF",bytes)).getStatusCode().value(),key);
        }
    }
    private byte[] structureAttributesPdf(String kind,String edge,String subtype) throws Exception {
        try(var doc=org.apache.pdfbox.Loader.loadPDF(RealisticPdfFixture.create(null))) {
            var catalog=doc.getDocumentCatalog().getCOSObject();
            var tree=(org.apache.pdfbox.cos.COSDictionary)catalog.getDictionaryObject("StructTreeRoot");
            var document=(org.apache.pdfbox.cos.COSDictionary)tree.getDictionaryObject("K");
            var element=(org.apache.pdfbox.cos.COSDictionary)document.getDictionaryObject("K");
            if(kind.endsWith("NoType")) {
                element.removeItem(org.apache.pdfbox.cos.COSName.TYPE);
                kind=kind.replace("NoType", "");
            }
            var attributes=new org.apache.pdfbox.cos.COSDictionary();
            if(kind.equals("Table")) {
                element.setName("S","TH");
                var table=new org.apache.pdfbox.cos.COSDictionary();table.setName("Type","StructElem");table.setName("S","Table");table.setItem("P",document);
                var row=new org.apache.pdfbox.cos.COSDictionary();row.setName("Type","StructElem");row.setName("S","TR");row.setItem("P",table);row.setItem("K",element);
                table.setItem("K",row);document.setItem("K",table);element.setItem("P",row);
                attributes.setName("O","Table");attributes.setName("Scope","Column");
            } else {
                attributes.setName("O","Layout");attributes.setName("Placement","Block");
            }
            if(edge!=null) {
                var action=new org.apache.pdfbox.cos.COSDictionary();action.setName("S",subtype);
                if(edge.equals("Key"))attributes.setString(subtype,"synthetic");
                else if(edge.equals("A"))attributes.setName("S",subtype);
                else if(edge.equals("AA")){var events=new org.apache.pdfbox.cos.COSDictionary();events.setItem("WC",action);attributes.setItem("AA",events);}
                else if(edge.equals("Next")){attributes.setName("S","GoTo");var dest=new org.apache.pdfbox.cos.COSArray();dest.add(doc.getPage(0));dest.add(org.apache.pdfbox.cos.COSName.getPDFName("Fit"));attributes.setItem("D",dest);var next=new org.apache.pdfbox.cos.COSArray();next.add(action);attributes.setItem("Next",next);}
                else if(edge.equals("Type")){action.setName("Type","Action");attributes.setItem("Other",action);}
                else attributes.setItem(edge,action);
            }
            if(kind.equals("Revisions")) {
                var revisions=new org.apache.pdfbox.cos.COSArray();revisions.add(attributes);revisions.add(org.apache.pdfbox.cos.COSInteger.ZERO);
                var updated=new org.apache.pdfbox.cos.COSDictionary();updated.setName("O","Layout");updated.setName("Placement","Inline");
                revisions.add(updated);revisions.add(org.apache.pdfbox.cos.COSInteger.ONE);element.setInt("R",1);element.setItem("A",revisions);
            } else element.setItem("A",attributes);
            var out=new java.io.ByteArrayOutputStream();doc.save(out);return out.toByteArray();
        }
    }
    @Test void actionContextsAndIndirectNextCannotBypassValidation() throws Exception {
        for(String edge:List.of("A","AA","OpenAction","Next","Type"))for(String subtype:List.of("GoTo","URI","Launch","JavaScript")) {
            try(var doc=org.apache.pdfbox.Loader.loadPDF(RealisticPdfFixture.create(null))) {
                var action=new org.apache.pdfbox.cos.COSDictionary();action.setName("S",subtype);
                var dest=new org.apache.pdfbox.cos.COSArray();dest.add(doc.getPage(0));dest.add(org.apache.pdfbox.cos.COSName.getPDFName("Fit"));action.setItem("D",dest);
                var catalog=doc.getDocumentCatalog().getCOSObject();
                if(edge.equals("AA")){var events=new org.apache.pdfbox.cos.COSDictionary();events.setItem("WC",action);catalog.setItem("AA",events);}
                else if(edge.equals("Next")){var parent=new org.apache.pdfbox.cos.COSDictionary();parent.setName("S","GoTo");parent.setItem("D",dest);var next=new org.apache.pdfbox.cos.COSArray();next.add(action);parent.setItem("Next",next);catalog.setItem("OpenAction",parent);}
                else if(edge.equals("Type")){action.setName("Type","Action");catalog.setItem("Other",action);}
                else catalog.setItem(edge,action);
                var out=new java.io.ByteArrayOutputStream();doc.save(out);byte[] bytes=out.toByteArray();
                if(subtype.equals("GoTo"))put(1,7,UUID.randomUUID().toString(),"PDF",bytes);
                else assertEquals(415,assertThrows(ResponseStatusException.class,()->put(1,7,UUID.randomUUID().toString(),"PDF",bytes)).getStatusCode().value(),edge+subtype);
            }
        }
    }
    @Test void realisticExternalActionsRejected() throws Exception {
        for(String action:List.of("URI","Launch","JavaScript")) {
            var bytes=RealisticPdfFixture.create(action);
            assertEquals(415,assertThrows(ResponseStatusException.class,()->put(1,7,UUID.randomUUID().toString(),"PDF",bytes)).getStatusCode().value());
        }
    }
    @Test void activePdfRejected()throws Exception {
        try(var doc=org.apache.pdfbox.Loader.loadPDF(pdf)) {
            doc.getDocumentCatalog().setOpenAction(new org.apache.pdfbox.pdmodel.interactive.action.PDActionJavaScript("app.alert('x')"));
            var out=new java.io.ByteArrayOutputStream();doc.save(out);
            assertEquals(415,assertThrows(ResponseStatusException.class,()->put(1,7,UUID.randomUUID().toString(),"PDF",out.toByteArray())).getStatusCode().value());
        }
    }
    @Test void symlinkAndReplacedRootFailClosed()throws Exception {
        String key=UUID.randomUUID().toString();var r=put(1,7,key,"PDF",pdf);
        Path blob=Files.list(root).filter(p->p.toString().endsWith(".blob")).findFirst().orElseThrow();Files.delete(blob);Files.createSymbolicLink(blob,Path.of("/etc/passwd"));
        assertThrows(ResponseStatusException.class,()->storage.status(1,7,key));
        assertThrows(ResponseStatusException.class,()->storage.resource(1,r.referencia()));
        Files.delete(blob);Path moved=root.resolveSibling(root.getFileName()+"-old");Files.move(root,moved);Files.createDirectory(root);Files.setPosixFilePermissions(root,PosixFilePermissions.fromString("rwx------"));
        assertThrows(ResponseStatusException.class,()->put(1,7,UUID.randomUUID().toString(),"PDF",pdf));
        Files.delete(root);Files.move(moved,root);
    }
    @Test void concurrentRetrySingleBlob()throws Exception {
        String key=UUID.randomUUID().toString();var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->put(1,7,key,"PDF",pdf));var b=pool.submit(()->put(1,7,key,"PDF",pdf));assertEquals(a.get(),b.get());
            assertEquals(1,Files.list(root).filter(p->p.toString().endsWith(".blob")).count());
        } finally{pool.shutdownNow();}
    }
    @Test void concurrentDistinctIntentsCannotOversubscribeQuotaAndMissingBlobRemainsReserved()throws Exception {
        ReflectionTestUtils.setField(storage,"courseQuota",(long)pdf.length);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> attempt=()->{try{put(1,7,UUID.randomUUID().toString(),"PDF",pdf);return 200;}catch(ResponseStatusException e){return e.getStatusCode().value();}};
            var a=pool.submit(attempt);var b=pool.submit(attempt);var statuses=new java.util.ArrayList<>(java.util.List.of(a.get(),b.get()));java.util.Collections.sort(statuses);assertEquals(java.util.List.of(200,507),statuses);
            Path blob=Files.list(root).filter(p->p.toString().endsWith(".blob")).findFirst().orElseThrow();Files.delete(blob);
            assertEquals(507,assertThrows(ResponseStatusException.class,()->put(1,7,UUID.randomUUID().toString(),"PDF",pdf)).getStatusCode().value());
        } finally{pool.shutdownNow();}
    }
    @Test void failedWriteReservationResumesAndGcPreservesReferences()throws Exception {
        String key=UUID.randomUUID().toString();var r=put(1,7,key,"PDF",pdf);
        Path blob=Files.list(root).filter(p->p.toString().endsWith(".blob")).findFirst().orElseThrow();Files.delete(blob);
        assertNull(fresh().status(1,7,key));assertEquals(r,put(1,7,key,"PDF",pdf));
        Path reserve=Files.list(root).filter(p->p.toString().endsWith(".reserve")).findFirst().orElseThrow();var props=new Properties();try(var in=Files.newInputStream(reserve)){props.load(in);}props.setProperty("created","0");try(var out=Files.newOutputStream(reserve)){props.store(out,"");}
        assertEquals(0,storage.reconcile(1,Set.of(r.referencia())));assertTrue(Files.exists(blob));
        assertEquals(1,storage.reconcile(1,Set.of()));assertFalse(Files.exists(blob));
        assertThrows(ResponseStatusException.class,()->storage.bind(1,7,0,r.referencia(),true));
        assertThrows(ResponseStatusException.class,()->put(1,7,key,"PDF",pdf));
    }
    @Test void reconciliationAdvancesBeyondTenTombstonesAndKeepsOtherCourse() throws Exception {
        var keep=put(2,7,UUID.randomUUID().toString(),"PDF",pdf);
        for(int n=0;n<12;n++)put(1,7,UUID.randomUUID().toString(),"PDF",pdf);
        try(var entries=Files.list(root)){for(var path:entries.filter(p->p.toString().endsWith(".reserve")).toList()) {
            var props=new Properties();try(var in=Files.newInputStream(path)){props.load(in);}props.setProperty("created","0");try(var out=Files.newOutputStream(path)){props.store(out,"");}
        }}
        assertEquals(10,storage.reconcile(1,Set.of()));assertEquals(2,storage.reconcile(1,Set.of()));assertEquals(0,storage.reconcile(1,Set.of()));
        assertEquals(0,storage.reservedBytes(1));assertEquals(pdf.length,storage.reservedBytes(2));
        try(var in=storage.resource(2,keep.referencia()).getInputStream()){assertArrayEquals(pdf,in.readAllBytes());}
    }

}
