import com.prism.music.ui.components.InsetSeparatorPolicy as Android
import com.prism.desktop.InsetSeparatorPolicy as Desktop
fun main(){
    var n=0
    for(d in listOf(1f,1.25f,1.5f,2f,2.625f,3f,4f,5f,6f)){
        check(Android.pixels(d)==Desktop.pixels(d));check(Android.pixels(d)>=1);n+=2
    }
    for(i in 0..1000){val x=i/1000f;check(Android.light(x)==Desktop.light(x));check(Android.opacity(x)==if(x>.35f).1f else .12f);check(Android.opacity(x)==Desktop.opacity(x));n+=3}
    for(count in 0..100){for(index in -1..count){val expected=index>=0&&index<count-1;check(Android.hasNext(index,count)==expected);check(Desktop.hasNext(index,count)==expected);n+=2}}
    println("PASS: $n independent separator policy assertions (density, luminance, section boundaries).")
}
