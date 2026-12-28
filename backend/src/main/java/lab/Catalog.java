package lab;

import java.util.List;

public record Catalog(List<Lab> labs, List<Device> devices, List<Course> courses, List<Material> materials) {
    public record Lab(Long id, String code, String name, String location, String description) { }
    public record Device(Long id, String code, Long lab_id, String name, String description) { }
    public record Course(Long id, String code, String name, String description, List<Long> lab_ids) { }
    public record Material(Long id, Long lab_id, String type, String title, String content) { }

    public Catalog {
        labs = List.copyOf(labs);
        devices = List.copyOf(devices);
        courses = List.copyOf(courses);
        materials = List.copyOf(materials);
    }
}
