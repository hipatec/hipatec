package com.solucao.hipatec.service;

import java.io.*;
import java.nio.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.security.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Private durable staging. All reservations count until explicitly reconciled under course lock. */
@Component
public class MaterialUploadStorage {
    @Value("${hipatec.uploads.diretorio:}") private String directory;
    @Value("${hipatec.uploads.quota-curso-bytes:134217728}") private long courseQuota;
    @Value("${hipatec.uploads.quota-autora-bytes:268435456}") private long authorQuota;
    @Value("${hipatec.uploads.quota-total-bytes:1073741824}") private long totalQuota;
    private Object rootKey;
    private static final Object JVM_LOCK = new Object();
    public record Receipt(String referencia, String sha256, long tamanho, long versao) {}
    private static ResponseStatusException error(HttpStatus code, String text) { return new ResponseStatusException(code,text); }
    static String hash(byte[] data) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)); }
        catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    static String key(int course, int author, String intention) {
        if(intention==null || !intention.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")) throw error(HttpStatus.BAD_REQUEST,"Intenção inválida.");
        return hash((course+":"+author+":"+intention).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    public static boolean managed(String link) { return link!=null && link.matches("material:u[0-9a-f]{64}\\.(pdf|mp4)"); }
    private static String id(String link) { if(!managed(link)) throw error(HttpStatus.BAD_REQUEST,"Referência inválida.");return link.substring(10,74); }
    private interface Work<T> { T run(SecureDirectoryStream<Path> dir) throws IOException; }
    private <T> T locked(Work<T> work) {
        synchronized(JVM_LOCK) {
            if(directory==null || directory.isBlank()) throw error(HttpStatus.SERVICE_UNAVAILABLE,"Upload local não configurado.");
            Path root=Path.of(directory).toAbsolutePath().normalize();
            try {
                if(!root.equals(root.toRealPath()) || !Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS)) throw new IOException("Unsafe root");
                var attrs=Files.readAttributes(root,PosixFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
                if(!attrs.permissions().equals(PosixFilePermissions.fromString("rwx------"))) throw new IOException("Private root must be 0700");
                if(rootKey==null) rootKey=attrs.fileKey();
                if(!Objects.equals(rootKey,attrs.fileKey())) throw new IOException("Root replaced");
                try(var stream=Files.newDirectoryStream(root)) {
                    if(!(stream instanceof SecureDirectoryStream<Path> dir)) throw new IOException("SecureDirectoryStream required");
                    var opened=dir.getFileAttributeView(BasicFileAttributeView.class).readAttributes();
                    if(!Objects.equals(rootKey,opened.fileKey())) throw new IOException("Root replaced while opening");
                    try(var lock=dir.newByteChannel(Path.of(".lock"),Set.of(StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS),PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))) {
                        if(!(lock instanceof FileChannel channel)) throw new IOException("File locking unavailable");
                        try(var held=channel.lock()) { return work.run(dir); }
                    }
                }
            } catch(IOException e) { throw error(HttpStatus.SERVICE_UNAVAILABLE,"Armazenamento indisponível; preserve o arquivo e confira a mesma intenção."); }
        }
    }
    private static boolean exists(SecureDirectoryStream<Path> d,String n) throws IOException {
        try { var a=d.getFileAttributeView(Path.of(n),BasicFileAttributeView.class,LinkOption.NOFOLLOW_LINKS).readAttributes();if(!a.isRegularFile()) throw new IOException("Nonregular entry");return true; }
        catch(NoSuchFileException e) { return false; }
    }
    private static byte[] read(SecureDirectoryStream<Path> d,String n,int limit) throws IOException {
        try(var c=d.newByteChannel(Path.of(n),Set.of(StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS));var in=Channels.newInputStream(c)) {
            var bytes=in.readNBytes(limit+1);if(bytes.length>limit) throw new IOException("Oversized record");return bytes;
        }
    }
    private static Properties metadata(SecureDirectoryStream<Path> d,String id) throws IOException {
        var p=new Properties();p.load(new ByteArrayInputStream(read(d,id+".reserve",4096)));return p;
    }
    private void syncRoot() throws IOException {
        Path root=Path.of(directory).toAbsolutePath().normalize();
        if(!Objects.equals(rootKey,Files.readAttributes(root,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS).fileKey())) throw new IOException("Root replaced");
        try(var channel=FileChannel.open(root,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)) {channel.force(true);}
    }
    private void write(SecureDirectoryStream<Path> d,String name,byte[] bytes) throws IOException {
        try(var c=d.newByteChannel(Path.of(name),Set.of(StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS),PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))) {
            var b=ByteBuffer.wrap(bytes);while(b.hasRemaining())c.write(b);((FileChannel)c).force(true);
        }
        syncRoot();
    }
    private static long number(Properties p,String k) throws IOException {try{return Long.parseLong(p.getProperty(k));}catch(RuntimeException e){throw new IOException("Invalid reservation",e);}}
    private static Receipt receipt(Properties p,String id) throws IOException {return new Receipt("material:u"+id+(p.getProperty("type").equals("PDF")?".pdf":".mp4"),p.getProperty("sha256"),number(p,"size"),number(p,"version"));}
    public Receipt store(int course,int author,long version,String intention,String type,String expected,byte[] bytes) {
        String id=key(course,author,intention);
        if(!Set.of("PDF","VIDEO").contains(type) || expected==null || !expected.matches("[0-9a-f]{64}") || !expected.equals(hash(bytes))) throw error(HttpStatus.BAD_REQUEST,"Tipo ou hash não confere.");
        if(bytes.length==0 || bytes.length>(type.equals("PDF")?10:32)*1024*1024) throw error(HttpStatus.PAYLOAD_TOO_LARGE,"Material excede o limite.");
        validate(type,bytes);
        return locked(d -> {
            Properties p;
            if(exists(d,id+".reserve")) {
                p=metadata(d,id);
                if(!Objects.equals(p.getProperty("sha256"),expected) || number(p,"version")!=version || !Objects.equals(p.getProperty("type"),type) || number(p,"size")!=bytes.length) throw error(HttpStatus.CONFLICT,"Intenção já usada com outros dados.");
                if(exists(d,id+".gone")) throw error(HttpStatus.CONFLICT,"Upload encerrado. Selecione novamente o arquivo.");
            } else {
                long total=0,own=0,perCourse=0;
                for(Path entry:d) {
                    String name=entry.getFileName().toString();
                    if(!name.matches("[0-9a-f]{64}\\.reserve")) continue;
                    String other=name.substring(0,64);var r=metadata(d,other);
                    if(exists(d,other+".gone") && !exists(d,other+".blob") && !exists(d,other+".part")) continue;
                    long size=number(r,"size");total=Math.addExact(total,size);
                    if(number(r,"author")==author)own=Math.addExact(own,size);
                    if(number(r,"course")==course)perCourse=Math.addExact(perCourse,size);
                }
                if(total>totalQuota-bytes.length || own>authorQuota-bytes.length || perCourse>courseQuota-bytes.length) throw error(HttpStatus.INSUFFICIENT_STORAGE,"Cota local de materiais atingida.");
                p=new Properties();p.setProperty("course",Integer.toString(course));p.setProperty("author",Integer.toString(author));p.setProperty("version",Long.toString(version));p.setProperty("size",Integer.toString(bytes.length));p.setProperty("sha256",expected);p.setProperty("type",type);p.setProperty("created",Long.toString(System.currentTimeMillis()));
                var out=new ByteArrayOutputStream();p.store(out,"Private upload reservation");
                if(exists(d,id+".meta-part"))d.deleteFile(Path.of(id+".meta-part"));
                write(d,id+".meta-part",out.toByteArray());
                d.move(Path.of(id+".meta-part"),d,Path.of(id+".reserve"));syncRoot();
            }
            if(exists(d,id+".blob")) {if(!hash(read(d,id+".blob",32*1024*1024)).equals(expected)) throw new IOException("Corrupt upload");return receipt(p,id);}
            if(exists(d,id+".part")) d.deleteFile(Path.of(id+".part"));
            write(d,id+".part",bytes);
            d.move(Path.of(id+".part"),d,Path.of(id+".blob"));syncRoot();
            return receipt(p,id);
        });
    }
    public Receipt status(int course,int author,String intention) {
        String id=key(course,author,intention);
        return locked(d -> {if(!exists(d,id+".reserve") || !exists(d,id+".blob") || exists(d,id+".gone")) return null;var p=metadata(d,id);if(!hash(read(d,id+".blob",32*1024*1024)).equals(p.getProperty("sha256")))throw new IOException("Corrupt upload");return receipt(p,id);});
    }
    public void bind(int course,int author,long version,String link,boolean unchanged) {
        String id=id(link);
        locked(d -> {var p=metadata(d,id);if(!receipt(p,id).referencia().equals(link) || number(p,"course")!=course || number(p,"author")!=author || (!unchanged && number(p,"version")!=version) || exists(d,id+".gone") || !exists(d,id+".blob"))throw error(HttpStatus.CONFLICT,"Upload não pertence a esta versão do curso. Confira a versão salva.");return null;});
    }
    /** Caller holds course DB lock, so no edit can introduce references during reclamation. */
    public int reconcile(int course,java.util.Set<String> references) {
        return locked(d -> {
            int removed=0;
            for(Path entry:d) {
                String name=entry.getFileName().toString();if(!name.matches("[0-9a-f]{64}\\.reserve"))continue;
                String id=name.substring(0,64);var p=metadata(d,id);
                if(exists(d,id+".gone") && !exists(d,id+".blob") && !exists(d,id+".part"))continue;
                if(number(p,"course")!=course || System.currentTimeMillis()-number(p,"created")<86400000L || references.contains(receipt(p,id).referencia()))continue;
                // Durable tombstone fences later attempts to bind this reference before deleting bytes.
                if(!exists(d,id+".gone"))write(d,id+".gone",new byte[]{1});
                for(String ext:List.of(".blob",".part"))if(exists(d,id+ext))d.deleteFile(Path.of(id+ext));
                syncRoot();if(++removed>=10)break;
            }
            return removed;
        });
    }
    public long reservedBytes(int course) {
        return locked(d -> {
            long bytes=0;
            for(Path entry:d) {
                String name=entry.getFileName().toString();if(!name.matches("[0-9a-f]{64}\\.reserve"))continue;
                String id=name.substring(0,64);var p=metadata(d,id);
                if(number(p,"course")==course && !(exists(d,id+".gone") && !exists(d,id+".blob") && !exists(d,id+".part")))bytes=Math.addExact(bytes,number(p,"size"));
            }
            return bytes;
        });
    }
    public org.springframework.core.io.Resource resource(int course,String link) {
        String id=id(link);
        return locked(d -> {
            var p=metadata(d,id);if(!receipt(p,id).referencia().equals(link) || number(p,"course")!=course || exists(d,id+".gone"))throw error(HttpStatus.NOT_FOUND,"Material indisponível.");
            // Open descriptor before releasing directory lock; path replacement cannot redirect the stream.
            var channel=d.newByteChannel(Path.of(id+".blob"),Set.of(StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS));
            long size=number(p,"size");if(channel.size()!=size){channel.close();throw new IOException("Invalid size");}
            return new org.springframework.core.io.InputStreamResource(Channels.newInputStream(channel)) {
                @Override public long contentLength(){return size;}
            };
        });
    }
    static void validate(String type,byte[] bytes) {
        // Full parsers are implemented below; a declared MIME/extension is never evidence.
        if(type.equals("PDF")) {
            try(var pdf=org.apache.pdfbox.Loader.loadPDF(bytes)) {
                if(pdf.isEncrypted() || pdf.getNumberOfPages()<1 || pdf.getNumberOfPages()>2000) throw new IOException("Unsupported PDF");
                // Context belongs to the edge: /S also names structure tags, transparency and labels.
                record Node(org.apache.pdfbox.cos.COSBase value,int context) {}
                var seen=new HashSet<Node>();var pending=new ArrayDeque<Node>();
                pending.add(new Node(pdf.getDocumentCatalog().getCOSObject(),0));
                while(!pending.isEmpty()) {
                    var node=pending.remove();var value=node.value();int context=node.context();
                    if(!seen.add(node))continue;
                    if(seen.size()>100000)throw new IOException("PDF too complex");
                    if(value instanceof org.apache.pdfbox.cos.COSObject o){if(o.getObject()!=null)pending.add(new Node(o.getObject(),context));}
                    else if(value instanceof org.apache.pdfbox.cos.COSArray array){
                        // OpenAction may be a destination array, while Next arrays contain actions.
                        for(var v:array)pending.add(new Node(v,context==3?0:context));
                    } else if(value instanceof org.apache.pdfbox.cos.COSDictionary dict) {
                        // StructElem /A holds attributes (possibly revision arrays), not necessarily actions.
                        boolean action=context==1 || context==3 || (context==4 && dict.containsKey(org.apache.pdfbox.cos.COSName.S)) || "Action".equals(dict.getNameAsString(org.apache.pdfbox.cos.COSName.TYPE));
                        if(action && !"GoTo".equals(dict.getNameAsString(org.apache.pdfbox.cos.COSName.S)))throw new IOException("PDF action");
                        // Type is optional for StructElem; S (structure tag) and P (parent) are required.
                        boolean structure="StructElem".equals(dict.getNameAsString(org.apache.pdfbox.cos.COSName.TYPE))
                            || (!dict.containsKey(org.apache.pdfbox.cos.COSName.TYPE)
                                && !dict.containsKey(org.apache.pdfbox.cos.COSName.SUBTYPE)
                                && dict.getNameAsString(org.apache.pdfbox.cos.COSName.S)!=null
                                && dict.getDictionaryObject(org.apache.pdfbox.cos.COSName.P) instanceof org.apache.pdfbox.cos.COSDictionary);
                        for(var entry:dict.entrySet()) {
                            String key=entry.getKey().getName();
                            if(Set.of("JS","JavaScript","Launch","EmbeddedFiles","EF","RichMedia","XFA","AcroForm","URI","SubmitForm","GoToR").contains(key))throw new IOException("Active PDF");
                            int next=key.equals("A") && structure && !action && context!=2?4
                                :context==2 || key.equals("A") || (action && key.equals("Next"))?1:key.equals("AA")?2:key.equals("OpenAction")?3:0;
                            pending.add(new Node(entry.getValue(),next));
                        }
                    }
                }
            } catch(IOException|RuntimeException e){throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"Envie PDF legível, sem criptografia, formulários, scripts, anexos ou links ativos.");}
        } else {
            var b=ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);boolean ftyp=false,moov=false,mdat=false;
            while(b.remaining()>=8) {
                int start=b.position();long size=Integer.toUnsignedLong(b.getInt());byte[] tag=new byte[4];b.get(tag);String name=new String(tag,java.nio.charset.StandardCharsets.US_ASCII);
                if(size==1){if(b.remaining()<8)throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"MP4 inválido.");size=b.getLong();}
                if(size==0)size=bytes.length-start;
                if(size<b.position()-start || size>bytes.length-start)throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"MP4 truncado.");
                if(name.equals("ftyp")){if(start!=0 || size<24)throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"MP4 inválido.");String brand=new String(bytes,b.position(),4,java.nio.charset.StandardCharsets.US_ASCII);ftyp=Set.of("isom","iso2","mp41","mp42","avc1").contains(brand);}
                if(name.equals("moov")){moov=size>16;validateBoxes(bytes,b.position(),start+(int)size,0,"moov");}
                if(name.equals("mdat"))mdat=size>8;
                if(name.equals("moof"))throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"MP4 fragmentado não suportado.");
                b.position(start+(int)size);
            }
            if(b.remaining()!=0 || !ftyp || !moov || !mdat)throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"Envie um contêiner MP4 completo, não fragmentado. Sem conversão de codecs.");
        }
    }
    /** Bounds every nested structural box; reject external data references and unsupported sample entries. */
    private static void validateBoxes(byte[] bytes,int start,int end,int depth,String container) {
        if(depth>12)throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"MP4 complexo demais.");
        var b=ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);b.position(start);boolean child=false;var names=new HashSet<String>();
        while(b.position()<end) {
            int at=b.position();if(end-at<8)throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"Caixa MP4 truncada.");
            long size=Integer.toUnsignedLong(b.getInt());byte[] tag=new byte[4];b.get(tag);String name=new String(tag,java.nio.charset.StandardCharsets.US_ASCII);
            if(size<8 || size>end-at)throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"Caixa MP4 inválida.");
            int until=at+(int)size;names.add(name);
            if(Set.of("trak","mdia","minf","stbl","dinf").contains(name)){validateBoxes(bytes,at+8,until,depth+1,name);child=true;}
            if(name.equals("stsd")) {
                if(size<24)throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"Descrição MP4 ausente.");
                b.position(at+12);int count=b.getInt();if(count<1 || count>8)throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"Descrição MP4 inválida.");
                for(int i=0;i<count;i++) {
                    int sample=b.position();if(until-sample<8)throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"Amostra MP4 truncada.");
                    int length=b.getInt();b.get(tag);String codec=new String(tag,java.nio.charset.StandardCharsets.US_ASCII);
                    if(length<8 || length>until-sample || !Set.of("avc1","mp4a").contains(codec))throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"Use MP4 com H.264 e, se houver áudio, AAC. Não há transcodificação.");
                    int header=codec.equals("avc1")?86:36;if(length<=header)throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"Configuração do codec ausente.");
                    validateBoxes(bytes,sample+header,sample+length,depth+1,codec);b.position(sample+length);
                }
                if(b.position()!=until)throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"Descrição MP4 inconsistente.");
            }
            if(name.equals("dref")) {
                if(size!=28 || ByteBuffer.wrap(bytes,at+12,4).getInt()!=1 || ByteBuffer.wrap(bytes,at+16,4).getInt()!=12
                    || !new String(bytes,at+20,4,java.nio.charset.StandardCharsets.US_ASCII).equals("url ") || ByteBuffer.wrap(bytes,at+24,4).getInt()!=1)
                    throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"MP4 com referência externa não suportado.");
            }
            b.position(until);
        }
        Set<String> required=switch(container) {
            case "moov" -> Set.of("mvhd","trak");case "trak" -> Set.of("tkhd","mdia");
            case "mdia" -> Set.of("mdhd","hdlr","minf");case "minf" -> Set.of("stbl","dinf");
            case "dinf" -> Set.of("dref");case "stbl" -> Set.of("stsd","stts","stsc","stsz");
            case "avc1" -> Set.of("avcC");case "mp4a" -> Set.of("esds");default -> Set.of();
        };
        if(!names.containsAll(required) || (container.equals("stbl") && !names.contains("stco") && !names.contains("co64")))throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"Estrutura MP4 incompleta.");
        if(depth==0 && !child)throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"MP4 sem trilhas.");
    }

}
