package lab;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

public record Catalog(List<Lab> labs, List<Device> devices, List<Course> courses, List<Material> materials) {
    public record Lab(Long id, String code, String name, String location, String description) { }
    public record Device(Long id, String code, Long lab_id, String name, String description) { }
    public record Course(Long id, String code, String name, String description, List<Long> lab_ids) { }
    public record Material(Long id, Long lab_id, String type, String title, String content) { }

    // 与周表判定、课表导入、统计及预约助手共用作息。
    @JsonProperty("periods")
    public List<Slots.Period> getPeriods() { return Slots.PERIODS; }

    public Catalog {
        labs = List.copyOf(labs);
        devices = List.copyOf(devices);
        courses = List.copyOf(courses);
        materials = List.copyOf(materials);
    }
}
