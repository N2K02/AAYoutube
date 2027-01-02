//! Bounded index for the existing app-owned WebView state message. Does not
//! interpret URLs, request media, run commands, or own player state.
const MAX_TEXT:usize=65_536;
const MAX_QUEUE:usize=40;
const HEADER:usize=11;
const OUT:usize=HEADER+3*MAX_QUEUE;
struct Reader<'a>{s:&'a[u16],i:usize}
impl Reader<'_>{
    fn peek(&self)->Option<u16>{self.s.get(self.i).copied()}
    fn take(&mut self,c:u8)->bool{if self.peek()==Some(u16::from(c)){self.i+=1;true}else{false}}
    fn ws(&mut self){while matches!(self.peek(),Some(9|10|13|32)){self.i+=1;}}
    // Escaped strings use the legacy platform decoder, preserving its
    // Unicode/escape/coercion semantics. Direct UTF-16 is retained losslessly.
    fn string(&mut self)->Option<(usize,usize)>{
        if !self.take(b'"'){return None;}
        let a=self.i;
        loop{match self.peek()?{
            34=>{let b=self.i;self.i+=1;return Some((a,b));}
            0..=31|92=>return None,
            _=>self.i+=1,
        }}
    }
    fn literal(&mut self,text:&[u8])->Option<()>{
        for &c in text{if !self.take(c){return None;}}Some(())
    }
    fn digits(&mut self)->bool{let a=self.i;while matches!(self.peek(),Some(48..=57)){self.i+=1;}self.i>a}
    fn number(&mut self)->Option<(usize,usize)>{
        let a=self.i;self.take(b'-');
        if !self.take(b'0') && (!matches!(self.peek(),Some(49..=57))||!self.digits()){return None;}
        if self.take(b'.')&&!self.digits(){return None;}
        // Unusual numeric forms and coercion stay with Android JSON.
        if matches!(self.peek(),Some(69|101))||self.i-a>20||self.s[a..self.i]==[45,48]{return None;}
        Some((a,self.i))
    }
    fn boolean(&mut self)->Option<bool>{
        match self.peek()? {116=>{self.literal(b"true")?;Some(true)},102=>{self.literal(b"false")?;Some(false)},_=>None}
    }
    fn scalar(&mut self)->Option<()>{
        match self.peek()? {
            34=>{self.string()?;Some(())},
            116|102=>{self.boolean()?;Some(())},
            110=>self.literal(b"null"),
            45|48..=57=>{self.number()?;Some(())},
            _=>None,
        }
    }
}
fn key_is(s:&[u16],key:&[u8])->bool{s.len()==key.len()&&s.iter().zip(key).all(|(&a,&b)|a==u16::from(b))}
fn pack(a:usize,b:usize)->i64{((a as i64)<<32)|(b as i64)}
fn span(x:(usize,usize))->i64{pack(x.0,x.1)}
fn key(r:&mut Reader<'_>,seen:&mut[(usize,usize)],used:&mut usize)->Option<(usize,usize)>{
    r.ws();let(a,b)=r.string()?;
    if *used==seen.len()||seen[..*used].iter().any(|&(x,y)|r.s[x..y]==r.s[a..b]){return None;}
    seen[*used]=(a,b);*used+=1;
    r.ws();if !r.take(b':'){return None;}r.ws();
    Some((a,b))
}
const STRINGS:[&[u8];5]=[b"id",b"title",b"artist",b"art",b"follow"];
const FLAGS:[&[u8];9]=[b"playing",b"userPaused",b"buffering",b"stuck",b"ended",b"live",b"ad",b"next",b"prev"];
const NUMBERS:[&[u8];4]=[b"pos",b"dur",b"rate",b"qualityReloadMs"];
const QUEUE:[&[u8];3]=[b"id",b"t",b"a"];
fn queue(r:&mut Reader<'_>,out:&mut[i64])->Option<usize>{
    if !r.take(b'['){return None;}r.ws();
    let mut count=0;
    if !r.take(b']'){
        loop{
            r.ws();if !r.take(b'{')||count>=256{return None;}r.ws();
            let mut values=[-1;3];let mut seen=[(0,0);32];let mut used=0;
            if !r.take(b'}'){
                loop{
                    let(a,b)=key(r,&mut seen,&mut used)?;
                    if let Some(i)=QUEUE.iter().position(|name|key_is(&r.s[a..b],name)){values[i]=span(r.string()?);}
                    else{r.scalar()?;}
                    r.ws();if r.take(b'}'){break;}if !r.take(b','){return None;}
                }
            }
            if count<MAX_QUEUE{out.get_mut(count*3..count*3+3)?.copy_from_slice(&values);}
            count+=1;r.ws();if r.take(b']'){break;}if !r.take(b','){return None;}
        }
    }
    Some(count.min(MAX_QUEUE))
}
fn scan(s:&[u16],out:&mut[i64])->Option<usize>{
    if out.len()<OUT{return None;}
    out[..OUT].fill(-1);out[5]=0;out[10]=0;
    let mut r=Reader{s,i:0};r.ws();if !r.take(b'{'){return None;}r.ws();
    let mut seen=[(0,0);64];let mut used=0;
    if !r.take(b'}'){
        loop{
            let(a,b)=key(&mut r,&mut seen,&mut used)?;
            if let Some(i)=STRINGS.iter().position(|name|key_is(&r.s[a..b],name)){out[i]=span(r.string()?);}
            else if let Some(i)=FLAGS.iter().position(|name|key_is(&r.s[a..b],name)){if r.boolean()?{out[5]|=1<<i;}}
            else if let Some(i)=NUMBERS.iter().position(|name|key_is(&r.s[a..b],name)){out[6+i]=span(r.number()?);}
            else if key_is(&r.s[a..b],b"queue"){out[10]=queue(&mut r,&mut out[HEADER..])? as i64;}
            else{r.scalar()?;}
            r.ws();if r.take(b'}'){break;}if !r.take(b','){return None;}
        }
    }
    r.ws();if r.i!=s.len(){return None;}
    Some(HEADER+3*out[10] as usize)
}
/// Caller owns the immutable UTF-16 source and writable nonoverlapping result.
/// Only fixed checked capacity is accepted; no native allocation or state.
#[no_mangle]
pub unsafe extern "C" fn aay_player_state(s:*const u16,n:usize,out:*mut i64,cap:usize)->i32{
    if s.is_null()||out.is_null()||n>MAX_TEXT||cap!=OUT{return -1;}
    let s=unsafe{core::slice::from_raw_parts(s,n)};
    let out=unsafe{core::slice::from_raw_parts_mut(out,cap)};
    scan(s,out).map_or(-1,|used|used as i32)
}
#[cfg(test)]
mod tests{
    use super::*;
    fn run(s:&str)->Option<Vec<i64>>{let mut out=vec![0;OUT];let n=scan(&s.encode_utf16().collect::<Vec<_>>(),&mut out)?;out.truncate(n);Some(out)}
    #[test]fn canonical_state_and_queue(){
        let s=r#"{"id":"a","title":"Café🧪","playing":true,"userPaused":false,"pos":1.25,"queue":[{"id":"a","t":"Title"},{"id":""}]}"#;
        let result=run(s).unwrap();assert_eq!(result[5],1);assert_eq!(result[10],2);assert_eq!(result.len(),17);
        let data=s.encode_utf16().collect::<Vec<_>>();let value=result[1];
        assert_eq!(String::from_utf16(&data[(value>>32) as usize..(value as u32) as usize]).unwrap(),"Café🧪");
        assert_eq!(run("{}").unwrap()[5],0);
    }
    #[test]fn bounds_and_legacy_fallback(){
        for s in [r#"{"id":"a","id":"b"}"#,r#"{"id":"\u0061"}"#,r#"{"playing":"true"}"#,
            r#"{"pos":1e2}"#,r#"{"queue":[1]}"#,r#"{"id":null}"#,r#"{"pos":-0}"#,r#"{"pos":01}"#,
            r#"{"queue":[{}],}"#,r#"{"unknown":{}}"#,r#"{"pos":1.}"#,r#"{} trailing"#]{assert!(run(s).is_none(),"{s}");}
        let s=format!("[{}{{}}]","{},".repeat(40));
        assert_eq!(run(&format!("{{\"queue\":{s}}}")).unwrap()[10],40);
        assert!(run(&format!("{{\"queue\":[{}{{}}]}}","{},".repeat(256))).is_none());
    }
}
