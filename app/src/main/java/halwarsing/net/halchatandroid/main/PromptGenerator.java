package halwarsing.net.halchatandroid.main;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Промпт HalChat-RP из краткого описания, как promptGenerator.js на вебе: самый похожий шаблон из базы сайта плюс имя, возраст и пол из описания.
 * Веб сравнивает тексты моделью rubert-tiny2 (ONNX), здесь сходство считается по словам
 */
final class PromptGenerator {
    static final int DESC_MAX=1000;
    private static final int STEM=5; // начало слова вместо основы: «добрая» и «добрый» - одно слово

    private static final Pattern WORD=Pattern.compile("[а-яa-zё]+");
    private static final Pattern AGE=Pattern.compile("(?:ей|ему|мне|тебе|возраст)\\s*-?\\s*(\\d{1,3})(?!\\d)|(?<!\\d)(\\d{1,3})\\s*(?:лет|год)");
    //После «зовут» и «имя» имя бывает со строчной, после «я» и «девушка» со строчной обычно не имя
    private static final Pattern[] NAMES={
            Pattern.compile("(?<!\\p{L})(?:[Зз]овут|[Ии]мя|[Ии]мени)\\s+([а-яА-ЯёЁa-zA-Z]{3,})"),
            Pattern.compile("(?<!\\p{L})(?:[Яя]|[Дд]евушка|[Пп]арень|[Мм]ужчина|[Жж]енщина)\\s+([А-ЯЁA-Z][а-яА-ЯёЁa-zA-Z]{2,})"),
            Pattern.compile("(?<=\\s)([А-ЯЁA-Z][а-яёa-z][а-яА-ЯёЁa-zA-Z]+)")
    };
    private static final Set<String> MALE=new HashSet<>(Arrays.asList("парень","кун","мужчина","бойфренд","друг","он","ему","его","дед","батя"));
    private static final Set<String> FEMALE=new HashSet<>(Arrays.asList("девушка","тян","женщина","подруга","жена","она","ей","ее","её","милфа","мама"));
    private static final String[] MALE_DESC={"парень","мужчина","дед","мужской"};
    private static final String[] FEMALE_DESC={"девушка","женщина","бабушка","женский","милфа","мама"};

    /** Шаблон базы: desc - описание для сравнения, text - промпт с {NAME}, {AGE}, {GENDER}, {GENDER_FACE}, {EXTRA} */
    static class Template {
        private final String desc,text;

        Template(String desc,String text) {
            this.desc=desc.toLowerCase(Locale.ROOT);
            this.text=text;
        }
    }

    private PromptGenerator() {}

    /**
     * Собирает промпт
     *
     * @param templates База шаблонов, не пустая
     * @param text Описание персонажа своими словами
     * @param name Имя из поля «Имя», пустое - ищется в описании
     * @return Промпт
     */
    static String generate(List<Template> templates,String text,String name) {
        List<String> words=words(text.toLowerCase(Locale.ROOT));
        boolean isMale=false,isFemale=false;
        for(String word:words) {
            isMale|=MALE.contains(word);
            isFemale|=FEMALE.contains(word);
        }
        boolean onlyMale=isMale&&!isFemale,onlyFemale=isFemale&&!isMale;

        String template=findTemplate(templates,words,onlyMale,onlyFemale).text;
        if(!template.contains("{EXTRA}"))template+="{EXTRA}";
        return template.replace("{NAME}",name.isEmpty()?findName(text):name)
                .replace("{AGE}",findAge(text))
                .replace("{GENDER}",onlyMale?"парень":onlyFemale?"девушка":"подруга")
                .replace("{GENDER_FACE}",onlyMale?"мужского":"женского")
                .replace("{EXTRA}","\n\nДополнительные пожелания от пользователя: "+text);
    }

    private static Template findTemplate(List<Template> templates,List<String> words,boolean onlyMale,boolean onlyFemale) {
        //В скольких шаблонах встречается слово: частые весят меньше
        List<Set<String>> stems=new ArrayList<>();
        Map<String,Integer> counts=new HashMap<>();
        for(Template t:templates) {
            Set<String> s=stems(words(t.desc));
            stems.add(s);
            for(String stem:s)counts.merge(stem,1,Integer::sum);
        }
        Set<String> user=stems(words);

        Template best=templates.get(0);
        double bestScore=Double.NEGATIVE_INFINITY;
        for(int i=0;i<templates.size();i++) {
            Template t=templates.get(i);
            double score=similarity(user,stems.get(i),counts,templates.size());
            //Штраф за другой пол и надбавка за совпавшие слова - как на вебе
            boolean tMale=containsAny(t.desc,MALE_DESC),tFemale=containsAny(t.desc,FEMALE_DESC);
            if(onlyMale&&tFemale&&!tMale||onlyFemale&&tMale&&!tFemale)score-=0.5;
            for(String word:words)if(word.length()>3&&t.desc.contains(word))score+=0.15;
            if(score>bestScore) {
                bestScore=score;
                best=t;
            }
        }
        return best;
    }

    //Косинус между наборами слов с весом idf
    private static double similarity(Set<String> a,Set<String> b,Map<String,Integer> counts,int total) {
        double common=0;
        for(String stem:a)if(b.contains(stem))common+=weight(stem,counts,total);
        double norm=norm(a,counts,total)*norm(b,counts,total);
        return norm==0?0:common/norm;
    }

    private static double norm(Set<String> stems,Map<String,Integer> counts,int total) {
        double sum=0;
        for(String stem:stems)sum+=weight(stem,counts,total);
        return Math.sqrt(sum);
    }

    private static double weight(String stem,Map<String,Integer> counts,int total) {
        Integer count=counts.get(stem);
        double idf=Math.log(1+(double)total/(count==null?1:count));
        return idf*idf;
    }

    private static List<String> words(String lower) {
        List<String> out=new ArrayList<>();
        Matcher m=WORD.matcher(lower);
        while(m.find())out.add(m.group());
        return out;
    }

    private static Set<String> stems(List<String> words) {
        Set<String> out=new HashSet<>();
        for(String word:words)if(word.length()>2)out.add(word.substring(0,Math.min(STEM,word.length())));
        return out;
    }

    private static boolean containsAny(String text,String[] words) {
        for(String word:words)if(text.contains(word))return true;
        return false;
    }

    private static String findAge(String text) {
        Matcher m=AGE.matcher(text.toLowerCase(Locale.ROOT));
        if(!m.find())return "20";
        return m.group(1)!=null?m.group(1):m.group(2);
    }

    private static String findName(String text) {
        for(Pattern pattern:NAMES) {
            Matcher m=pattern.matcher(text);
            if(!m.find())continue;
            String name=m.group(1);
            return name.substring(0,1).toUpperCase(Locale.ROOT)+name.substring(1).toLowerCase(Locale.ROOT);
        }
        return "Алина";
    }
}
