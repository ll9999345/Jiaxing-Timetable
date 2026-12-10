package cn.local.zfjw.schedule;
import com.xingheyuzhuan.shiguangschedule.ui.campus.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
public class ExamLayoutTest {
    @Test public void compactTimesPreserveWeekYearAndClock(){
        assertEquals("2027-01-15  14:00-16:00  ·  第20周 周五",CampusExamsScreenKt.compactExamTime("第20周,周5,(2027-01-15),14:00-16:00"));
        assertEquals("另行安排",CampusExamsScreenKt.compactExamTime("另行安排"));
    }
    @Test public void nextAndPastRemainVisible(){
        CampusExam a=new CampusExam("a","2026-11-11","","",""),b=new CampusExam("b","2026-12-09 14:00","","",""),
            c=new CampusExam("c","2026-12-09 9:00","","",""),d=new CampusExam("d","","","","");
        var groups=CampusExamsScreenKt.examGroups(Arrays.asList(a,b,d,c),"2026-12-09");
        assertEquals(Arrays.asList(c,b,d),groups.getFirst());assertEquals(List.of(a),groups.getSecond());
    }
}
