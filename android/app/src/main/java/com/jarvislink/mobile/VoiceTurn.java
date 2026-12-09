package com.jarvislink.mobile;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class VoiceTurn {
    private static final Map<String,String> ACTIONS=Map.ofEntries(
      Map.entry("open notepad","open notepad"), Map.entry("open calculator","open calculator"),
      Map.entry("open calc","open calculator"), Map.entry("show me calculator","open calculator"),
      Map.entry("open file explorer","open file explorer"), Map.entry("open explorer","open file explorer"),
      Map.entry("open task manager","open task manager"), Map.entry("show task manager","open task manager"),
      Map.entry("open chrome","open chrome"),Map.entry("open google chrome","open chrome"),
      Map.entry("open youtube","open youtube"),Map.entry("open you tube","open youtube"),
      Map.entry("open github","open github"),Map.entry("open git hub","open github"),
      Map.entry("open linkedin","open linkedin"),Map.entry("open linked in","open linkedin"),
      Map.entry("volume up","volume up"),Map.entry("turn up the volume","volume up"),
      Map.entry("turn the volume up","volume up"),Map.entry("increase volume","volume up"),
      Map.entry("volume down","volume down"),Map.entry("turn down the volume","volume down"),
      Map.entry("turn the volume down","volume down"),Map.entry("decrease volume","volume down"),
      Map.entry("mute","mute"),Map.entry("mute audio","mute"),Map.entry("mute the audio","mute"),
      Map.entry("play pause","play pause"),Map.entry("pause playback","play pause"),
      Map.entry("toggle playback","play pause"),Map.entry("next track","next track"),
      Map.entry("next song","next track"),Map.entry("skip this song","next track"),
      Map.entry("previous track","previous track"),Map.entry("previous song","previous track"),
      Map.entry("show desktop","show desktop"),Map.entry("show the desktop","show desktop"),
      Map.entry("show me the desktop","show desktop"));
    static final class Choice {
        final List<String> actions; final String reply; final boolean hangUp;
        Choice(List<String> actions,String reply,boolean hangUp){this.actions=actions;this.reply=reply;this.hangUp=hangUp;}
    }
    private static Choice say(String words){return new Choice(List.of(),words,false);}
    private static String tidy(String text){
        return text.toLowerCase(Locale.ROOT).trim().replaceAll("[.!?]+$","").trim().replaceAll("\\s+"," ");
    }
    static Choice interpret(String text,String previous,boolean active){
        String raw=tidy(text).replaceFirst("^(?:hey )?jarvis[, ]+","");
        if(active&&raw.matches("(?:(?:please) +)?(?:end the call|end call|end this call|stop the call|hang up|stop)(?: please)?"))
            return new Choice(List.of(),"Call ended.",true);
        if(raw.matches("(?:hi|hey|hello|good morning|good evening)(?: jarvis)?"))return say("Hi. What would you like to do on your laptop?");
        if(raw.matches("(?:thanks|thank you)(?: jarvis)?"))return say("You're welcome. What's next?");
        if(raw.matches("(?:what (?:can you do|do you support)|help|show commands|how does this work)"))
            return say("Try opening Calculator, Notepad, Chrome, or YouTube. I can also adjust volume, change tracks, or show the desktop. You can say: open Calculator and then open Notepad.");
        if(raw.matches("what did you (?:do|just do)|what was (?:the|your) last (?:task|action)"))
            return say(previous==null?"I haven't sent a laptop action in this chat yet.":"The last action Windows accepted was: "+previous+".");
        if(raw.matches("(?:repeat|again|repeat that|do that again|one more time)(?: please)?"))
            return previous==null?say("There's no previous action to repeat yet."):new Choice(List.of(previous),null,false);
        if(raw.matches("(?:are you connected|check the connection|check connection|are you online)"))
            return new Choice(List.of("@status"),null,false);
        String[] parts=raw.split("\\s*,?\\s+(?:and then|and|then)\\s+");
        if(parts.length>3)return say("I can handle up to three supported actions in one request. Nothing was sent.");
        List<String> actions=new ArrayList<>();
        for(String part:parts){
            String v=tidy(part).replaceFirst("^(?:(?:can you|could you|would you|please) +){0,3}","")
                .replaceFirst(" +(?:on (?:my|the) (?:laptop|pc|computer)|for me)(?: +please)?$","")
                .replaceFirst(" +please$","").replaceFirst("^launch ","open ");
            String action=ACTIONS.get(v);
            if(action==null)return say("I didn't recognize that as a supported laptop action. Nothing was sent. Say help for examples.");
            actions.add(action);
        }
        return new Choice(List.copyOf(actions),null,false);
    }
}
