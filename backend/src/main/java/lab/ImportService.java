package lab;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.time.LocalDate;
import java.util.stream.Collectors;
import java.io.ByteArrayOutputStream;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

@Service
public class ImportService {
    static final List<String> HEADER=List.of("室号","课程号","日期","起始节次","结束节次","所需设备编号");
    private final JdbcTemplate db;
    private final ObjectMapper json;
    public ImportService(JdbcTemplate db,ObjectMapper json) {this.db=db;this.json=json;}
    public record Line(int row_no,List<String> fields) {}
    public record Detail(int row_no,String result,String reason) {}
    public record Summary(String batch_id,List<Detail> rows,Map<String,Integer> counts) {}
    record Lesson(long room,long course,LocalDate day,int first,int last,String devices) {
        boolean intersects(Lesson other) {
            return room==other.room && day.equals(other.day) && Slots.overlaps(first,last,other.first,other.last);
        }
    }

    byte[] template() {
        try(var book=new XSSFWorkbook();var out=new ByteArrayOutputStream()) {
            Sheet sheet=book.createSheet("实验课表");
            Row head=sheet.createRow(0);
            Row row=sheet.createRow(1);
            List<String> sample=List.of("A301","K01",LocalDate.now().plusDays(3).toString(),"1","2","D01");
            for(int i=0;i<HEADER.size();i++) {
                head.createCell(i).setCellValue(HEADER.get(i));
                row.createCell(i).setCellValue(sample.get(i));
                sheet.setColumnWidth(i,18*256);
            }
            sheet.createFreezePane(0,1);
            book.write(out);
            return out.toByteArray();
        } catch(java.io.IOException e){throw new Problem(500,"无法生成课表模板");}
    }

    static String read(Cell cell,DataFormatter fmt) {
        if(cell==null) return "";
        if(cell.getCellType()==CellType.FORMULA) throw new Problem(400,"请先将公式转换为纯值");
        if(cell.getCellType()==CellType.NUMERIC && DateUtil.isCellDateFormatted(cell))
            return cell.getLocalDateTimeCellValue().toLocalDate().toString();
        return fmt.formatCellValue(cell).trim();
    }

    List<Line> parse(MultipartFile file) {
        if(file.isEmpty() || file.getSize()>1048576 || file.getOriginalFilename()==null ||
            !file.getOriginalFilename().toLowerCase(Locale.ROOT).endsWith(".xlsx"))
            throw new Problem(400,"请使用不超过 1 MB 的 XLSX 课表");
        try(var input=file.getInputStream();var wb=new XSSFWorkbook(input)) {
            if(wb.getNumberOfSheets()!=1) throw new Problem(400,"请只保留一个工作表");
            Sheet sheet=wb.getSheetAt(0);
            DataFormatter fmt=new DataFormatter(Locale.ROOT);
            List<Line> list=new ArrayList<>();
            if(sheet.getRow(0)==null) throw new Problem(400,"缺少表头");
            for(Row row:sheet) {
                var fields=new ArrayList<String>();
                for(int i=0;i<6;i++) fields.add(read(row.getCell(i),fmt));
                if(row.getRowNum()==0) {
                    if(!fields.equals(HEADER)) throw new Problem(400,"表头不一致，请下载模板");
                    continue;
                }
                if(fields.stream().allMatch(String::isBlank)) continue;
                if(list.size()>=200) throw new Problem(400,"单次最多导入 200 行");
                list.add(new Line(row.getRowNum()+1,fields));
            }
            if(list.isEmpty()) throw new Problem(400,"课表中没有数据");
            return list;
        } catch(Problem e){throw e;}
        catch(Exception e){throw new Problem(400,"无法读取 XLSX，请检查文件");}
    }

    private long lookup(String sql,String field,Object... args) {
        var values=db.queryForList(sql,Long.class,args);
        if(values.isEmpty()) throw new IllegalArgumentException(field);
        return values.get(0);
    }

    private Lesson resolve(Line line) {
        var f=line.fields;
        long room=lookup("SELECT id FROM lab WHERE code=?","室号不存在",f.get(0));
        long course=lookup("""
            SELECT c.id FROM course c JOIN lab_course lc ON c.id=lc.course_id WHERE lc.lab_id=? AND c.code=?
            ""","课程号不存在或房间不支持该课程",room,f.get(1));
        LocalDate day;
        int first,last;
        try {
            day=LocalDate.parse(f.get(2));
            first=Integer.parseInt(f.get(3));
            last=Integer.parseInt(f.get(4));
            Slots.validate(day,first,last);
        } catch(Exception e) {throw new IllegalArgumentException("日期或节次不正确");}
        Set<Long> ids=new TreeSet<>();
        if(!f.get(5).isBlank()) for(String code:f.get(5).split("[,，、]",-1)) {
            ids.add(lookup("SELECT id FROM device WHERE code=? AND lab_id=?","设备编号或归属不正确",code.trim(),room));
        }
        String devices=ids.stream().map(Object::toString).collect(Collectors.joining(","));
        if(devices.length()>500) throw new IllegalArgumentException("设备列表过长");
        return new Lesson(room,course,day,first,last,devices);
    }

    private Detail classify(Line line,Lesson l,List<Lesson> prior) {
        int n=line.row_no;
        if(prior.contains(l) || !db.queryForList("""
             SELECT id FROM schedule WHERE lab_id=? AND course_id=? AND day=? AND start_slot=? AND end_slot=? AND device_ids=?
             """,Long.class,l.room,l.course,l.day,l.first,l.last,l.devices).isEmpty())
            return new Detail(n,"DUPLICATE","重复排课，跳过本行");
        if(Slots.passed(l.day,l.first)) return new Detail(n,"INVALID","日期或节次已过");
        String reason=line.fields.get(0)+" "+l.day+" 第 "+l.first+"–"+l.last+" 节";
        if(prior.stream().anyMatch(l::intersects) || !db.queryForList("""
            SELECT id FROM schedule WHERE lab_id=? AND day=? AND start_slot<=? AND end_slot>=?
            """,Long.class,l.room,l.day,l.last,l.first).isEmpty())
            return new Detail(n,"CONFLICT",reason+" 与课程冲突");
        if(!db.queryForList("""
            SELECT id FROM booking WHERE lab_id=? AND day=? AND start_slot<=? AND end_slot>=? AND status='ACTIVE'
            """,Long.class,l.room,l.day,l.last,l.first).isEmpty())
            return new Detail(n,"CONFLICT",reason+" 已有预约");
        if(!l.devices.isEmpty() && !db.queryForList("""
            SELECT id FROM availability WHERE lab_id=? AND day=? AND slot BETWEEN ? AND ?
            AND is_open=0 AND device_id<>0 AND FIND_IN_SET(device_id,?)>0
            """,Long.class,l.room,l.day,l.first,l.last,l.devices).isEmpty())
            return new Detail(n,"CONFLICT",reason+" 所需设备停用");
        return new Detail(n,"OK",reason+" 可排课");
    }

    Summary evaluate(String id,List<Line> lines,boolean write) {
        List<Lesson> prior=new ArrayList<>();
        List<Detail> details=new ArrayList<>();
        Map<String,Integer> counts=new LinkedHashMap<>();
        for(String key:List.of("OK","DUPLICATE","INVALID","CONFLICT")) counts.put(key,0);
        for(Line line:lines) {
            Detail detail;
            try {
                Lesson item=resolve(line);
                detail=classify(line,item,prior);
                if("OK".equals(detail.result)) {
                    prior.add(item);
                    if(write) {
                        db.update("""
                            INSERT INTO schedule(lab_id,course_id,day,start_slot,end_slot,device_ids,batch_id,row_no)
                            VALUES(?,?,?,?,?,?,?,?)
                            """,item.room,item.course,item.day,item.first,item.last,item.devices,id,line.row_no);
                        detail=new Detail(line.row_no,"OK",detail.reason.replace("可排课","已排课"));
                    }
                }
            } catch(IllegalArgumentException e){detail=new Detail(line.row_no,"INVALID",e.getMessage());}
            counts.merge(detail.result,1,Integer::sum);
            details.add(detail);
        }
        return new Summary(id,details,counts);
    }

    @Transactional(rollbackFor=Exception.class)
    public Summary preview(long uid,MultipartFile file) throws Exception {
        var lines=parse(file);
        String id=UUID.randomUUID().toString();
        db.update("INSERT INTO import_batch(id,owner_id,payload) VALUES(?,?,?)",id,uid,json.writeValueAsString(lines));
        return evaluate(id,lines,false);
    }

    @Transactional(rollbackFor=Exception.class)
    public Summary confirm(long uid,String id) throws Exception {
        var batches=db.queryForList("SELECT * FROM import_batch WHERE id=? AND owner_id=? FOR UPDATE",id,uid);
        if(batches.isEmpty()) throw new Problem(404,"批次不存在，请重新预检");
        var batch=batches.get(0);
        if(batch.get("result")!=null) return json.readValue((String)batch.get("result"),Summary.class);
        List<Line> lines=json.readValue((String)batch.get("payload"),new TypeReference<>(){});
        // Lock in ascending order once. No preview decision is trusted on confirmation.
        db.queryForList("SELECT id FROM lab ORDER BY id FOR UPDATE",Long.class);
        Summary result=evaluate(id,lines,true);
        db.update("UPDATE import_batch SET result=? WHERE id=?",json.writeValueAsString(result),id);
        return result;
    }
}

